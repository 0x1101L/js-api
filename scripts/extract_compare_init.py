#!/usr/bin/env python3
"""Extract only the init ELF from a legacy Android boot image, read-only."""
import gzip
import hashlib
import struct
import sys
from pathlib import Path

source, destination = map(Path, sys.argv[1:3])
image = source.read_bytes()
if image[:8] != b"ANDROID!" or len(image) < 40:
    raise ValueError("Not a legacy Android boot image")
kernel_size = struct.unpack_from("<I", image, 8)[0]
ramdisk_size = struct.unpack_from("<I", image, 16)[0]
page = struct.unpack_from("<I", image, 36)[0]
if not page or not ramdisk_size:
    raise ValueError("Invalid boot header")
start = page + ((kernel_size + page - 1) // page) * page
if start + ramdisk_size > len(image):
    raise ValueError("Truncated ramdisk")
archive = gzip.decompress(image[start:start + ramdisk_size])
pos = 0
found = None
while pos + 110 <= len(archive):
    header = archive[pos:pos + 110]
    if header[:6] not in (b"070701", b"070702"):
        raise ValueError("Invalid cpio header")
    fields = [int(header[6 + 8 * i:14 + 8 * i], 16) for i in range(13)]
    size, namesize = fields[6], fields[11]
    name_start = pos + 110
    if namesize < 1 or name_start + namesize > len(archive):
        raise ValueError("Invalid cpio name")
    name = archive[name_start:name_start + namesize - 1].decode("utf-8")
    body_start = (name_start + namesize + 3) & ~3
    if body_start + size > len(archive):
        raise ValueError("Truncated cpio entry")
    pos = (body_start + size + 3) & ~3
    if name == "TRAILER!!!":
        break
    if name == "init":
        if found is not None:
            raise ValueError("Duplicate init entry")
        found = archive[body_start:body_start + size]
else:
    raise ValueError("CPIO trailer not found")
if found is None or found[:4] != b"\x7fELF":
    raise ValueError("init ELF not found")
with destination.open("xb") as output:
    output.write(found)
print("boot sha256:", hashlib.sha256(image).hexdigest())
print("init sha256:", hashlib.sha256(found).hexdigest())
print("init bytes:", len(found), "saved to", destination)
