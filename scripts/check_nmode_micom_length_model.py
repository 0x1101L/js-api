#!/usr/bin/env python3
"""Verify binary identity and evaluate a host-only model of the observed checks."""

import argparse
import functools
import hashlib
import operator
import subprocess
from pathlib import Path


def validate_serial_model(frame):
    """Model the observed comparison-daemon serial-input branch, not the ELF."""
    if len(frame) < 8:
        return False
    sender = frame[1]
    if frame[0] != 0xff or not (1 <= sender <= 16 or 64 <= sender <= 86):
        return False
    if frame[3] not in (0, 1, 128):
        return False
    size = int.from_bytes(frame[6:8], "big")
    if size > 257 or len(frame) < size + 8:
        return False
    return functools.reduce(operator.xor, frame[: size + 7], 0) == frame[size + 7]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("micomd", type=Path)
    parser.add_argument("--objdump", type=Path, required=True)
    args = parser.parse_args()
    digest = hashlib.sha256(args.micomd.read_bytes()).hexdigest()
    expected = "853f1436c0e3f9fd76c8fdf76871dadc622e5c1cfc2e7943d8b9a40b5faf436b"
    if digest != expected:
        raise ValueError("Unexpected comparison MICOM daemon")
    print(f"Comparison micomd SHA-256 {digest}")
    print("Host-only model; does not execute ARM instructions or contact a device.")
    for start, end in ((0x10b0, 0x112e), (0x1130, 0x1288), (0x143c, 0x1502)):
        result = subprocess.run(
            [str(args.objdump), "-d", "--triple=thumbv7-none-linux-android",
             f"--start-address={start:#x}", f"--stop-address={end:#x}",
             str(args.micomd)], capture_output=True, text=True, check=True)
        print(result.stdout, end="")

    # Synthetic input only: header, seven data bytes, checksum.
    frame = bytearray([0xff, 0x01, 0x8a, 0x00, 0x81, 0x44, 0x00, 0x08] + [0] * 7)
    frame.append(functools.reduce(operator.xor, frame, 0))
    assert validate_serial_model(frame)
    assert int.from_bytes(frame[6:8], "big") - 1 == 7
    corrupt = bytearray(frame)
    corrupt[-1] ^= 1
    assert not validate_serial_model(corrupt)
    assert not validate_serial_model(frame[:-1])
    print("\nHost model: valid header/checksum and 7-byte data -> accepted by modeled checks.")
    print("Controls: bad checksum and incomplete frame -> rejected by modeled checks.")
    print("No claim is made that this frame occurs or reaches an actual vehicle.")


if __name__ == "__main__":
    main()
