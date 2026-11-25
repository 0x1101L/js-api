#!/usr/bin/env python3
"""Verify JS snapshot inputs and collect the excerpts for investigations 120–123."""

import argparse
import csv
import hashlib
from pathlib import Path


def method(tree, name, declaration):
    lines = (tree / name).read_text().splitlines()
    starts = [i for i, line in enumerate(lines) if line.startswith(declaration)]
    if len(starts) != 1:
        raise ValueError(f"Expected one {declaration!r} in {name}, got {len(starts)}")
    start = starts[0]
    end = lines.index(".end method", start + 1) + 1
    return excerpt(lines, name, start, end)


def excerpt(lines, name, start, end):
    return "\n".join([f"--- {name}:{start + 1}-{end} ---", *(
        f"{i + 1}: {lines[i]}" for i in range(start, end)
    )])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("odex_dir", type=Path)
    parser.add_argument("bluetooth_smali", type=Path)
    parser.add_argument("contacts_smali", type=Path)
    args = parser.parse_args()

    manifest = Path(__file__).resolve().parents[1] / "evidence/snapshot_odex_hashes_2026-11-21.tsv"
    action = b"com.broadcom.bt.hfdevice.profile.action.CONNECTION_STATE_CHANGED\0"
    checked = {}
    hits = []
    with manifest.open() as source:
        for row in csv.DictReader(source, delimiter="\t"):
            path = row["snapshot_path"]
            data = (args.odex_dir / Path(path).name).read_bytes()
            digest = hashlib.sha256(data).hexdigest()
            if len(data) != int(row["size"]) or digest != row["sha256"]:
                raise ValueError(f"Snapshot mismatch: {path}")
            checked[path] = digest
            if action in data:
                hits.append(f"{path}\t{data.count(action)}\t{digest}")
    if len(checked) != 84:
        raise ValueError(f"Expected 84 unique ODEX entries, got {len(checked)}")

    android = "com/android/bluetooth/btservice/"
    bt = "com/broadcom/bt/service/hfdevice/"
    contacts = "com/android/phone/services/"
    bt_tree = args.bluetooth_smali
    ct_tree = args.contacts_smali
    states = bt + "HfDeviceStateMachine"
    svc = bt + "HfDeviceService.smali"
    manager = contacts + "BTHFPManager.smali"
    event_handler = contacts + "BTHFPManager$HfDeviceEventHandler.smali"
    sms = "com/android/messages/SendSmsActivity.smali"
    sms_lines = (ct_tree / sms).read_text().splitlines()
    matches = [i for i, line in enumerate(sms_lines) if action[:-1].decode() in line]
    if len(matches) != 1:
        raise ValueError("Expected one exact connection action in the OEM message composer")
    filter_line = matches[0]

    excerpts = [
        (bt_tree, android + "AdapterService.smali", ".method processStart()V"),
        (bt_tree, android + "AdapterService.smali", ".method private setProfileServiceState("),
        (bt_tree, android + "ProfileService.smali", ".method public onCreate()V"),
        (bt_tree, android + "ProfileService.smali", ".method public onBind("),
        (bt_tree, android + "ProfileService.smali", ".method public onStartCommand("),
        (bt_tree, android + "ProfileService.smali", ".method private doStart("),
        (bt_tree, svc, ".method public initBinder()"),
        (bt_tree, svc, ".method protected start()Z"),
        (bt_tree, states + ".smali", ".method private constructor <init>("),
        (bt_tree, states + "$Connected.smali", ".method private processConnectionEvent("),
        (bt_tree, states + "$Disconnected.smali", ".method public enter()V"),
        (bt_tree, states + ".smali", ".method static synthetic access$602("),
        (bt_tree, states + ".smali", ".method public getDeviceIndicators("),
        (bt_tree, bt + "MobisBTCallStatusManager.smali", ".method public IDisconnectHF()V"),
        (bt_tree, bt + "MobisBTCallStatusManager.smali", ".method private ClearAllValues("),
        (bt_tree, svc, ".method broadcastConnectionState("),
        (bt_tree, svc, ".method registerEventHandler("),
        (bt_tree, svc, ".method unRegisterEventHandler("),
        (ct_tree, manager, ".method public onServiceConnected("),
        (ct_tree, manager, ".method private releaseResources()V"),
        (ct_tree, event_handler, ".method public onConnectionStateChange("),
        (ct_tree, event_handler, ".method public onMobisBTCallStatus("),
    ]
    for declaration in ("constructor <init>", "getService", "getRoam", "getSignal", "getBatteryCharge"):
        excerpts.append((bt_tree, bt + "HfDeviceStateData.smali", f".method {declaration}("))

    parts = [
        "JS V119 Bluetooth phone profile: original optimized ODEX excerpts, investigations 120–123.",
        "ODEX bytes verified against project inventory. Smali excerpts come from the supplied\n"
        "API 17 disassembly directories; this script does not redisassemble or resolve optimized opcodes.",
        f"{len(checked)} ODEX files verified. Connection action: {action[:-1].decode()}",
        f"Exact, NUL-terminated ASCII hits: {len(hits)} files (string hits are not receiver evidence).",
        "\n".join(hits),
        *(method(*item) for item in excerpts),
        excerpt(sms_lines, sms, filter_line - 6, filter_line + 20),
    ]
    print("\n\n".join(parts))


if __name__ == "__main__":
    main()
