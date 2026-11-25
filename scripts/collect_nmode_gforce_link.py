#!/usr/bin/env python3
"""Capture JS V119 G-force parser and its performance-calculation coupling."""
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
    data = args.odex.read_bytes()
    digest = hashlib.sha256(data).hexdigest()
    if len(data) != int(row["size"]) or digest != row["sha256"]:
        raise ValueError("JS N mode ODEX does not match snapshot")
    print(f"JS V119 N mode ODEX SHA-256 {digest}; raw quickened smali follows.")
    base = args.smali_root / "com/hkmc/app/nmode/service"
    entries = {
        "CANInformationAppService.smali": (
            "constructor <init>()V",
            "access$4300(",
            "access$1202(",
            "onGForceDataBitMasking([B)V",
            "onPowerTorqueTurboBoostBitMasking([B)V",
            "mPowerTorqueTurboCalc(FFFFFF)V",
        ),
        "CANInformationAppService$5.smali": ("onGForceDataReceived([B)V",),
        "CANInformationAppService$ServiceStatusHandler.smali": ("handleMessage(",),
    }
    for name, methods in entries.items():
        path = base / name
        content = path.read_bytes()
        lines = content.decode().splitlines()
        print(f"\n{name} SHA-256 {hashlib.sha256(content).hexdigest()}")
        for method in methods:
            start, = (i for i, line in enumerate(lines)
                      if line.startswith(".method ") and " " + method in line)
            end = lines.index(".end method", start + 1)
            print(f"\n--- {name}:{start + 1}-{end + 1} {method} ---")
            for i in range(start, end + 1):
                print(f"{i + 1}: {lines[i]}")


if __name__ == "__main__":
    main()
