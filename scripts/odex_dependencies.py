#!/usr/bin/env python3
"""Compare Dalvik ODEX dependency signatures without modifying the input files."""

import argparse
import struct
from collections import Counter
from pathlib import Path


def read_odex(path):
    data = path.read_bytes()
    if not data.startswith(b"dey\n"):
        raise ValueError(f"{path}: missing ODEX magic")
    dex, dex_len, start, length = struct.unpack_from("<4I", data, 8)
    end = start + length
    if (dex_len < 32 or dex + dex_len > len(data)
            or data[dex:dex + 4] != b"dex\n"
            or length < 16 or end > len(data)):
        raise ValueError(f"{path}: invalid DEX or dependency bounds")

    count, = struct.unpack_from("<I", data, start + 12)
    cursor = start + 16
    dependencies = []
    for _ in range(count):
        if cursor + 4 > end:
            raise ValueError(f"{path}: truncated dependency length")
        size, = struct.unpack_from("<I", data, cursor)
        cursor += 4
        signature_start = cursor + size
        if size < 2 or signature_start + 20 > end or data[signature_start - 1] != 0:
            raise ValueError(f"{path}: invalid dependency entry")
        name = data[cursor:signature_start - 1].decode()
        cursor = signature_start + 20
        dependencies.append((name, data[signature_start:cursor].hex()))
    if cursor != end:
        raise ValueError(f"{path}: unconsumed dependency data")
    return data[dex + 12:dex + 32].hex(), tuple(dependencies)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--app", type=Path, nargs="+", required=True)
    parser.add_argument("--framework-dir", type=Path, action="append", required=True)
    args = parser.parse_args()

    candidates = {}
    for root in args.framework_dir:
        for path in sorted(root.glob("*.odex")):
            signature, _ = read_odex(path)
            candidates.setdefault(path.name, []).append((path, signature))

    groups = {}
    for path in sorted(args.app):
        _, dependencies = read_odex(path)
        groups.setdefault(dependencies, []).append(path.name)

    print("group\texpected_path\texpected_dex_signature\tstatus\tfile\tactual_dex_signature")
    for group, (dependencies, apps) in enumerate(groups.items(), 1):
        print(f"# group {group}, {len(apps)} app(s): {', '.join(apps)}")
        counts = Counter()
        for path, signature in dependencies:
            choices = candidates.get(Path(path).name, [])
            if not choices:
                print(f"{group}\t{path}\t{signature}\tmissing\t-\t-")
                counts["missing"] += 1
                continue
            matched = False
            for candidate, actual in choices:
                state = "match" if signature == actual else "mismatch"
                print(f"{group}\t{path}\t{signature}\t{state}\t{candidate}\t{actual}")
                matched |= signature == actual
            counts["match" if matched else "mismatch"] += 1
        print(f"# group {group}: {counts['match']} matching, "
              f"{counts['mismatch']} mismatch only, {counts['missing']} missing")


if __name__ == "__main__":
    main()
