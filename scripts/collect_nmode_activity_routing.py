#!/usr/bin/env python3
"""Reproduce JS V119 N-mode Activity and view routing excerpts offline."""
import argparse
import hashlib
from pathlib import Path
import subprocess
import tempfile

EXPECTED = "d1031f6671cf769f83406268789e0b8b59aaa9c168d361574453abbc4e250ab5"
PACKAGE = "com/hkmc/app/nmode/ui/"
RANGES = {
    "NMode_MainActivity": [(428, 446), (1147, 1159), (3432, 3449), (5117, 5426), (5728, 5947)],
    "NMode_MainActivity$22": [(39, 45), (545, 585), (3219, 3323), (3433, 3462)],
    "NMode_MainActivity$27": [(591, 604)],
}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("odex", type=Path)
    parser.add_argument("sdk_lib", type=Path)
    args = parser.parse_args()
    if hashlib.sha256(args.odex.read_bytes()).hexdigest() != EXPECTED:
        raise SystemExit("Unexpected ODEX digest")
    jars = sorted(args.sdk_lib.rglob("*.jar"))
    if not jars:
        raise SystemExit("No SDK jars found")
    print("JS V119 HKMC_NModeApp.odex SHA-256:", EXPECTED)
    print("API 17 raw smali. Quickened operands are preserved without resolving names.")
    with tempfile.TemporaryDirectory(prefix="jsapi-nmode-routing-") as tmp:
        classes = ",".join(f"L{PACKAGE}{name};" for name in RANGES)
        subprocess.run(
            ["java", "-cp", ":".join(map(str, jars)), "com.android.tools.smali.baksmali.Main",
             "disassemble", "-a", "17", "--allow-odex-opcodes", "--classes", classes,
             "-o", tmp, str(args.odex)], check=True,
        )
        for name, spans in RANGES.items():
            data = (Path(tmp) / f"{PACKAGE}{name}.smali").read_bytes()
            print(f"\n{name}.smali SHA-256: {hashlib.sha256(data).hexdigest()}")
            lines = data.decode().splitlines()
            for first, last in spans:
                print(f"\n--- {first}-{last} ---")
                for index in range(first, last + 1):
                    print(f"{index}: {lines[index - 1]}")

if __name__ == "__main__":
    main()
