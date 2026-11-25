#!/usr/bin/env python3
"""Wrap a known raw ARM kernel as ELF for offline disassembly; never execute it."""
import hashlib
import struct
import sys
from pathlib import Path

source, destination = map(Path, sys.argv[1:3])
blob = source.read_bytes()
expected = "8a2a93f90bc21367ad8679f9b96627c70583e046cd455dfb8d7b03201de941d9"
if hashlib.sha256(blob).hexdigest() != expected:
    raise ValueError("Not the previously identified comparison kernel")
if destination.exists():
    raise FileExistsError(destination)
base = 0xc0008000
names = b"\0.text\0.shstrtab\0"
data_offset = 0x100
strings_offset = data_offset + len(blob)
section_offset = (strings_offset + len(names) + 3) & ~3
header = struct.pack("<16sHHIIIIIHHHHHH", b"\x7fELF\x01\x01\x01" + bytes(9),
                     2, 40, 1, base, 0, section_offset, 0x05000000,
                     52, 0, 0, 40, 3, 2)
sections = (
    bytes(40),
    struct.pack("<10I", 1, 1, 6, base, data_offset, len(blob), 0, 0, 4, 0),
    struct.pack("<10I", 7, 3, 0, 0, strings_offset, len(names), 0, 0, 1, 0),
)
out = bytearray(section_offset + 120)
out[:len(header)] = header
out[data_offset:data_offset + len(blob)] = blob
out[strings_offset:strings_offset + len(names)] = names
for index, section in enumerate(sections):
    out[section_offset + 40 * index:section_offset + 40 * (index + 1)] = section
destination.write_bytes(out)
print("Wrapped", expected, "at", hex(base), "->", destination)
print("Address mapping is a static-analysis assumption, not runtime proof.")
