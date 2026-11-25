#!/usr/bin/env python3
"""Inventory N mode entry-action strings in the selected JS ODEX snapshot."""
import argparse
import hashlib
from pathlib import Path

from inventory_reverse_broadcast_actions import EXCLUDED

ACTIONS = {
    "individual": b"com.hkmc.intent.action.ACTION_NMODE_INDIVIDUAL_MODE",
    "timer": b"com.hkmc.intent.action.ACTION_NMODE_PERFORMANCE_TIMER",
    "g_force": b"com.hkmc.intent.action.ACTION_NMODE_G_FORCE",
    "turbo": b"com.hkmc.intent.action.ACTION_NMODE_TURBO_BOOST",
    "torque": b"com.hkmc.intent.action.ACTION_NMODE_TORQUE",
    "power": b"com.hkmc.intent.action.ACTION_NMODE_POWER",
    "nmode": b"com.mobis.intent.action.NMODE",
    "gauge": b"com.mobis.intent.action.PERFORMANCE_GAUGE_SHORTCUT",
    "activity_entry": b"activityEntryPoint",
    "nmode_key": b"nmode_key",
    "gauge_key": b"performanceGauge_key",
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
    rows = ["app\tsnapshot_odex\tsize\tsha256\t" + "\t".join(ACTIONS)]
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
