#!/usr/bin/env python3
"""Capture JS V119 N mode receiver dispatch and activity entry."""
import argparse
import csv
import hashlib
from pathlib import Path
from inspect_manifest_axml import decode_manifest


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("odex", type=Path)
    parser.add_argument("smali_root", type=Path)
    parser.add_argument("apk", type=Path)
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

    apk_inventory = Path(__file__).resolve().parents[1] / "evidence/snapshot_apk_hashes_2026-11-21.tsv"
    with apk_inventory.open() as source:
        apk_row, = (r for r in csv.DictReader(source, delimiter="\t")
                    if r["snapshot_path"] == "/app/HKMC_NModeApp.apk")
    apk_digest = hashlib.sha256(args.apk.read_bytes()).hexdigest()
    if apk_digest != apk_row["sha256"]:
        raise ValueError("JS N mode APK does not match snapshot")
    print(f"JS V119 N mode APK SHA-256 {apk_digest}")
    for tag, line, attributes in decode_manifest(args.apk):
        if tag in ("manifest", "application") or (
                tag == "receiver" and attributes.get("name") ==
                "com.hkmc.app.nmode.receiver.NModeAppReceiver") or (
                tag == "action" and str(attributes.get("name", "")).startswith((
                    "com.hkmc.intent.action.ACTION_NMODE_",
                    "com.mobis.intent.action.NMODE",
                    "com.mobis.intent.action.PERFORMANCE_GAUGE_SHORTCUT",
                    "com.android.settings.ACTION_SYSTEM_DEFAULT",
                ))):
            print(f"{tag} line={line} {attributes}")

    files = {
        "receiver/NModeAppReceiver.smali": (
            "constructor <init>(", "checkUri(", "onNotifyIntentToService(",
            "onNotifyIntentToStartActivity(", "startNModeMainActivity(", "onReceive(",
            "setNModeReceiverListener(", "access$100(", "access$200(",
        ),
        "receiver/NModeAppReceiver$NotifyIntentToNModeServiceHandler.smali": ("handleMessage(",),
        "ui/NMode_MainActivity.smali": ("launchMode(", "onCreate(", "onNewIntent("),
        "utils/NModeUtils.smali": ("isPreferenceGuageProp(",),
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
