#!/usr/bin/env python3
"""Print selected elements from an APK's binary AndroidManifest.xml."""

from __future__ import annotations

import argparse
import struct
import zipfile
from pathlib import Path


def _length8(data: bytes, offset: int) -> tuple[int, int]:
    first = data[offset]
    if first & 0x80:
        return ((first & 0x7F) << 8) | data[offset + 1], offset + 2
    return first, offset + 1


def _strings(data: bytes, offset: int, header_size: int) -> list[str]:
    count, _, flags, strings_start, _ = struct.unpack_from("<IIIII", data, offset + 8)
    is_utf8 = bool(flags & 0x100)
    result = []
    for index in range(count):
        relative = struct.unpack_from("<I", data, offset + header_size + index * 4)[0]
        cursor = offset + strings_start + relative
        if is_utf8:
            _, cursor = _length8(data, cursor)  # UTF-16 character count
            byte_count, cursor = _length8(data, cursor)
            value = data[cursor : cursor + byte_count].decode("utf-8", "replace")
        else:
            char_count = struct.unpack_from("<H", data, cursor)[0]
            value = data[cursor + 2 : cursor + 2 + char_count * 2].decode(
                "utf-16le", "replace"
            )
        result.append(value)
    return result


def decode_manifest(apk: Path) -> list[tuple[str, int, dict[str, str | bool]]]:
    with zipfile.ZipFile(apk) as archive:
        data = archive.read("AndroidManifest.xml")

    if struct.unpack_from("<H", data, 0)[0] != 0x0003:
        raise ValueError(f"Not Android binary XML: {apk}")

    strings: list[str] = []
    elements = []
    offset = struct.unpack_from("<H", data, 2)[0]
    while offset < len(data):
        chunk_type, header_size, chunk_size = struct.unpack_from("<HHI", data, offset)
        if chunk_size < header_size or offset + chunk_size > len(data):
            raise ValueError(f"Malformed XML chunk at 0x{offset:x}: {apk}")

        if chunk_type == 0x0001:
            strings = _strings(data, offset, header_size)
        elif chunk_type == 0x0102:
            line = struct.unpack_from("<I", data, offset + 8)[0]
            name_index = struct.unpack_from("<I", data, offset + 20)[0]
            attr_start, attr_size, attr_count = struct.unpack_from(
                "<HHH", data, offset + 24
            )
            attributes: dict[str, str | bool] = {}
            first_attribute = offset + 16 + attr_start
            for index in range(attr_count):
                attribute = first_attribute + index * attr_size
                _, name, raw_value = struct.unpack_from("<III", data, attribute)
                _, _, value_type, value_data = struct.unpack_from(
                    "<HBBI", data, attribute + 12
                )
                key = strings[name]
                if raw_value != 0xFFFFFFFF:
                    value: str | bool = strings[raw_value]
                elif value_type == 0x03:
                    value = strings[value_data]
                elif value_type == 0x12:
                    value = bool(value_data)
                elif value_type in (0x10, 0x11):
                    value = str(value_data)
                else:
                    value = f"type=0x{value_type:02x}, data=0x{value_data:08x}"
                attributes[key] = value
            elements.append((strings[name_index], line, attributes))

        offset += chunk_size

    return elements


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", nargs="+", type=Path)
    args = parser.parse_args()
    selected = {
        "manifest",
        "permission",
        "provider",
        "path-permission",
        "grant-uri-permission",
        "receiver",
        "intent-filter",
        "action",
    }
    for apk in args.apk:
        print(f"APK {apk}")
        for tag, line, attributes in decode_manifest(apk):
            if tag in selected:
                print(f"{tag}\tline={line}\t{attributes}")


if __name__ == "__main__":
    main()
