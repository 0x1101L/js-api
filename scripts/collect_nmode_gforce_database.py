#!/usr/bin/env python3
"""Capture G-force database storage and query methods from JS V119 raw smali."""
import argparse
import csv
import hashlib
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("odex", type=Path)
    parser.add_argument("smali_root", type=Path)
    args = parser.parse_args()

    inventory = Path(__file__).resolve().parents[1] / "evidence/snapshot_odex_hashes_2026-11-21.tsv"
    with inventory.open() as source:
        row, = (r for r in csv.DictReader(source, delimiter="\t")
                if r["snapshot_path"] == "/app/HKMC_NModeApp.odex")
    odex = args.odex.read_bytes()
    digest = hashlib.sha256(odex).hexdigest()
    if len(odex) != int(row["size"]) or digest != row["sha256"]:
        raise ValueError("JS N mode ODEX does not match snapshot")
    print(f"JS V119 N mode ODEX SHA-256 {digest}; raw quickened smali follows.")

    files = {
        "data/db/NModeDBManager.smali": (
            "constructor <init>(", "gForceDataToContentValue(",
            "updateMAXGeForceValue(", "clearGForceContent(",
            "getGForceData(", "getGForceDataByAngle(", "getGForceDataByLastID(",
            "getGForceHistory(", "getMaxGForce(", "saveGForceInfo(",
            "updateGForceInfo(",
        ),
        "data/db/NModeDBManager$NModeDataHelper.smali": ("onCreate(",),
        "data/manager/NModeDataManager.smali": (
            "constructor <init>(", "getGForceData(", "getGForceDataByLastID(",
            "getGForceHistory(", "saveGForceInfo(", "updateGForceInfo(",
        ),
        "data/GForceData.smali": (
            "getAngle(", "getGForceDistance(", "getLatAccel(",
            "getLatAccelStat(", "getLongAccel(", "getLongAccelStat(",
            "setAngle(", "setGForceDistance(", "setId(", "setLatAccel(",
            "setLatAccelStat(", "setLongAccel(", "setLongAccelStat(",
        ),
    }
    base = args.smali_root / "com/hkmc/app/nmode"
    for name, methods in files.items():
        data = (base / name).read_bytes()
        lines = data.decode().splitlines()
        print(f"\n{name} SHA-256 {hashlib.sha256(data).hexdigest()}")
        for method in methods:
            start, = (i for i, line in enumerate(lines)
                      if line.startswith(".method ") and " " + method in line)
            end = lines.index(".end method", start + 1)
            print(f"\n--- {name}:{start + 1}-{end + 1} {method} ---")
            for i in range(start, end + 1):
                print(f"{i + 1}: {lines[i]}")


if __name__ == "__main__":
    main()
