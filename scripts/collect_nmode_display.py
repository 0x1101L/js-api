#!/usr/bin/env python3
"""Verify the JS N mode ODEX and collect calculation and display excerpts."""

import argparse
import csv
import hashlib
from pathlib import Path


SERVICE = "service/CANInformationAppService"
EXCERPTS = {
    SERVICE + ".smali": (
        "constructor <init>()V",
        "access$200(",
        "access$400(",
        "access$500(",
        "access$600(",
        "access$700(",
        "access$800(",
        "access$900(",
        "access$1000(",
        "access$3900(",
        "onCreate()V",
        "onPowerTorqueTurboBoostBitMasking([B)V",
        "mPowerTorqueTurboCalc(FFFFFF)V",
        "updatePTTValuesOnMainScreen()V",
        "getPowerValue()F",
        "getTorqueValue()F",
        "getTurboValue()F",
        "onBind(",
    ),
    SERVICE + "$ServiceStatusHandler.smali": ("handleMessage(",),
    SERVICE + "$3.smali": ("handleMessage(",),
    SERVICE + "$LocalBinder.smali": ("getService()",),
    "ui/NMode_MainActivity.smali": (
        "onPowerValueUpdateOnWidget()V",
        "onTorquValueUpdateOnWidget()V",
        "onTurboValueUpdateOnWidget()V",
    ),
    "ui/view/NModeMainView.smali": ("onUpdatePowerValueOnWidget()V",),
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("odex", type=Path)
    parser.add_argument("smali_tree", type=Path, help="Root of the raw smali output")
    args = parser.parse_args()

    manifest = Path(__file__).resolve().parents[1] / "evidence/snapshot_odex_hashes_2026-11-21.tsv"
    with manifest.open() as source:
        row, = (row for row in csv.DictReader(source, delimiter="\t")
                if row["snapshot_path"] == "/app/HKMC_NModeApp.odex")
    odex = args.odex.read_bytes()
    digest = hashlib.sha256(odex).hexdigest()
    if len(odex) != int(row["size"]) or digest != row["sha256"]:
        raise ValueError("N mode ODEX does not match the JS snapshot inventory")
    print(f"{row['snapshot_path']}  {len(odex)} bytes  SHA-256 {digest}")
    print("API 17 raw smali. Quickened operands have not been resolved.")

    for name, methods in EXCERPTS.items():
        path = "com/hkmc/app/nmode/" + name
        data = (args.smali_tree / path).read_bytes()
        print(f"\n{path}  SHA-256 {hashlib.sha256(data).hexdigest()}")
        lines = data.decode().splitlines()
        for method in methods:
            start, = (i for i, line in enumerate(lines)
                      if line.startswith(".method ") and " " + method in line)
            end = lines.index(".end method", start + 1)
            print(f"\n--- {path}:{start + 1}-{end + 1} ---")
            for i in range(start, end + 1):
                print(f"{i + 1}: {lines[i]}")


if __name__ == "__main__":
    main()
