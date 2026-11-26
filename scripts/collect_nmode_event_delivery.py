#!/usr/bin/env python3
"""Collect the comparison-system N mode event and callback path."""

import argparse
import hashlib
from pathlib import Path

EXPECTED = {
    "automotive.odex": "20aa2ec4575bb8637437c4d07ad6716bc7c6858b7edcdc364a9e0f58d01739c9",
    "automotive-service.odex": "5023a70da081a5443db9f5ec0c2b9779d3aacc606b6e11fd0a211d7be382c3e8",
}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("framework", type=Path, help="Directory with comparison ODEX inputs")
    p.add_argument("service_smali", type=Path, help="Comparison service smali root")
    p.add_argument("api_smali", type=Path, help="Comparison automotive API smali root")
    args = p.parse_args()
    print("Historical comparison-system extraction; current HMD5 and vehicle behavior remain unverified.")
    for name, expected in EXPECTED.items():
        digest = hashlib.sha256((args.framework / name).read_bytes()).hexdigest()
        if digest != expected:
            raise ValueError(f"Unexpected comparison ODEX: {name}")
        print(f"{name} SHA-256 {digest}")

    def extract(root, name, method, marker=None, finish=None):
        path = root / ("com/hkmc/micom/" + name)
        data = path.read_bytes()
        lines = data.decode().splitlines()
        start, = (i for i, s in enumerate(lines) if s.startswith(".method ") and method in s)
        end = lines.index(".end method", start + 1)
        if marker:
            start, = (i for i in range(start, end) if lines[i].strip() == marker)
            if finish:
                end = next(i for i in range(start + 1, end) if lines[i].strip() == finish)
        print(f"\n{path} SHA-256 {hashlib.sha256(data).hexdigest()}")
        print(f"--- {start + 1}-{end + 1}: {method} ---")
        for i in range(start, end + 1):
            print(f"{i + 1}: {lines[i]}")

    service = args.service_smali
    api = args.api_smali
    extract(service, "SystemService.smali", "onEvent(BBB[B)V", ":sswitch_11c6", ":sswitch_1208")
    extract(service, "SystemService.smali", "onEvent(BBB[B)V", "0x8143 -> :sswitch_1184", "0x8145 -> :sswitch_129f")
    extract(service, "SystemService$NModeHandler.smali", "forwardEvent(I[B)V")
    extract(service, "SystemService$NModeHandler.smali", "handleMessage(")
    extract(service, "SystemService.smali", "access$8200(")
    extract(service, "SystemService.smali", "onPowerTorqueTurboBoostReceived([B)V")
    extract(api, "INModeListener$Stub$Proxy.smali", "onPowerTorqueTurboBoostReceived([B)V")
    extract(api, "NModeManager$ServiceListenerProxy.smali", "onPowerTorqueTurboBoostReceived([B)V")
    extract(api, "NModeManager$1.smali", "handleMessage(")


if __name__ == "__main__":
    main()
