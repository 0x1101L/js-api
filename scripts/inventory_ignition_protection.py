#!/usr/bin/env python3
"""Inventory ignition protected-broadcast declarations in selected JS snapshot APKs."""
import argparse
import csv
import hashlib
from pathlib import Path

from inspect_manifest_axml import decode_manifest
from inventory_reverse_broadcast_actions import EXCLUDED

ACTIONS = ("com.hkmc.intent.action.SYSTEM_STATE_IGN1_ON", "com.hkmc.intent.action.SYSTEM_STATE_IGN1_OFF")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("apk_dir", type=Path)
    parser.add_argument("hashes_tsv", type=Path)
    parser.add_argument("output_tsv", type=Path)
    args = parser.parse_args()
    with args.hashes_tsv.open(encoding="utf-8", newline="") as file:
        expected = {row["app"]: row["sha256"] for row in csv.DictReader(file, delimiter="\t")}
    rows = []
    for apk in sorted(args.apk_dir.glob("*.apk")):
        if apk.stem in EXCLUDED:
            continue
        digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        if digest != expected.get(apk.stem):
            raise SystemExit(f"snapshot hash mismatch or missing inventory row: {apk.name}")
        declarations = [attrs.get("name") for tag, _line, attrs in decode_manifest(apk)
                        if tag == "protected-broadcast"]
        if any(not isinstance(name, str) or name.startswith("type=") for name in declarations):
            raise SystemExit(f"unresolved protected-broadcast name: {apk.name}")
        rows.append((apk.stem, digest, str(len(declarations)),
                     *["yes" if action in declarations else "no" for action in ACTIONS]))
    if len(rows) != 70:
        raise SystemExit(f"expected 70 selected APKs, found {len(rows)}")
    with args.output_tsv.open("w", encoding="utf-8", newline="") as file:
        writer = csv.writer(file, delimiter="\t", lineterminator="\n")
        writer.writerow(("app", "apk_sha256", "protected_broadcast_count", "declared_ign1_on", "declared_ign1_off"))
        writer.writerows(rows)
    print(f"verified={len(rows)} declared_ignition={sum(any(v == 'yes' for v in r[3:]) for r in rows)} output={args.output_tsv}")


if __name__ == "__main__":
    main()
