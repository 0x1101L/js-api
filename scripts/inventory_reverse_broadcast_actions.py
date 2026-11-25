#!/usr/bin/env python3
"""Inventory reverse-action strings in the selected JS ODEX snapshot."""
import argparse
import hashlib
from pathlib import Path

EXCLUDED = {
    "FusedLocation", "HKMC_DMB", "HKMC_Navi", "HKMC_NaviInteractiveGuide",
    "HKMC_Navi_Tpeg", "HKMC_RadioGE", "HKMC_TPEGService", "Mms",
    "NaviPopupService", "Phone_Plus", "TDMBPlayer", "TelephonyProvider",
    "WAPPushManager", "HKMC_TAppSafetyAndSecurity",
}
ACTIONS = {
    "reverse_on": b"com.hkmc.intent.action.REVERSE_ON",
    "reverse_off": b"com.hkmc.intent.action.REVERSE_OFF",
}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("odex_dir", type=Path)
    parser.add_argument("snapshot_hashes", type=Path)
    parser.add_argument("output_tsv", type=Path)
    args = parser.parse_args()

    expected = {}
    for line in args.snapshot_hashes.read_text(encoding="utf-8").splitlines()[1:]:
        path, size, digest = line.split("\t")
        name = Path(path).stem
        expected[name] = (int(size), digest)

    files = sorted(args.odex_dir.glob("*.odex"))
    rows = ["app\tsnapshot_odex\tsize\tsha256\treverse_on_string\treverse_off_string"]
    count = 0
    for path in files:
        if path.stem in EXCLUDED:
            continue
        data = path.read_bytes()
        digest = hashlib.sha256(data).hexdigest()
        observed = (len(data), digest)
        if expected.get(path.stem) != observed:
            raise SystemExit(f"snapshot hash mismatch or missing inventory row: {path.name}")
        count += 1
        flags = ["yes" if token in data else "no" for token in ACTIONS.values()]
        rows.append("\t".join((path.stem, "/app/" + path.name, str(len(data)), digest, *flags)))

    if count != 70:
        raise SystemExit(f"expected 70 in-scope ODEX files, verified {count}")
    args.output_tsv.parent.mkdir(parents=True, exist_ok=True)
    args.output_tsv.write_text("\n".join(rows) + "\n", encoding="utf-8")
    print(f"verified={count} output={args.output_tsv}")


if __name__ == "__main__":
    main()
