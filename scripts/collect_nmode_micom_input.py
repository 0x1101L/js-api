#!/usr/bin/env python3
"""Collect comparison MICOM frame parsing, dispatch, and buffer reuse evidence."""
import argparse
import hashlib
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("odex", type=Path)
    parser.add_argument("smali_root", type=Path)
    args = parser.parse_args()
    expected = "5023a70da081a5443db9f5ec0c2b9779d3aacc606b6e11fd0a211d7be382c3e8"
    digest = hashlib.sha256(args.odex.read_bytes()).hexdigest()
    if digest != expected:
        raise ValueError("Unexpected comparison automotive-service ODEX")
    print("Historical comparison-system extraction; current HMD5 and vehicle behavior remain unverified.")
    print(f"automotive-service.odex SHA-256 {digest}")
    specs = {
        "MicomPacketRunner.smali": ("validateMicomPacket(", "handlePacket(", "run()V"),
        "BufferPool.smali": ("create(I)[B", "delete([B)V"),
        "MicomService.smali": ("getEventService(B)",),
    }
    for name, methods in specs.items():
        path = args.smali_root / "com/hkmc/micom" / name
        data = path.read_bytes()
        lines = data.decode().splitlines()
        print(f"\n{path} SHA-256 {hashlib.sha256(data).hexdigest()}")
        for method in methods:
            start, = (i for i, line in enumerate(lines)
                      if line.startswith(".method ") and method in line)
            end = lines.index(".end method", start + 1)
            print(f"\n--- {name}:{start + 1}-{end + 1} {method} ---")
            for i in range(start, end + 1):
                print(f"{i + 1}: {lines[i]}")


if __name__ == "__main__":
    main()
