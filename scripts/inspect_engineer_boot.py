#!/usr/bin/env python3
"""Inspect engineer-mode markers and ueventd rule in a legacy boot image."""
import gzip
import hashlib
import struct
import sys
from pathlib import Path

image = Path(sys.argv[1]).read_bytes()
if image[:8] != b"ANDROID!" or len(image) < 40:
    raise ValueError("Not a legacy Android boot image")
kernel_size = struct.unpack_from("<I", image, 8)[0]
ramdisk_size = struct.unpack_from("<I", image, 16)[0]
page = struct.unpack_from("<I", image, 36)[0]
if not page or page + kernel_size > len(image):
    raise ValueError("Invalid kernel extent")
kernel = image[page:page + kernel_size]
ramdisk_start = page + ((kernel_size + page - 1) // page) * page
if ramdisk_start + ramdisk_size > len(image):
    raise ValueError("Invalid ramdisk extent")
print("boot sha256:", hashlib.sha256(image).hexdigest())
print("kernel sha256:", hashlib.sha256(kernel).hexdigest())
for marker in (b"daudio_eng_init\0", b"daudio_eng\0", b"em_setting_info"):
    position = kernel.find(marker)
    print("kernel marker:", marker.rstrip(b"\0").decode(),
          hex(position) if position >= 0 else "not found")

archive = gzip.decompress(image[ramdisk_start:ramdisk_start + ramdisk_size])
pos = 0
entries = 0
while pos + 110 <= len(archive):
    header = archive[pos:pos + 110]
    if header[:6] not in (b"070701", b"070702"):
        raise ValueError("Invalid cpio header")
    fields = [int(header[6 + 8 * i:14 + 8 * i], 16) for i in range(13)]
    size, namesize = fields[6], fields[11]
    start = pos + 110
    if namesize < 1 or start + namesize > len(archive):
        raise ValueError("Invalid cpio name")
    name = archive[start:start + namesize - 1].decode("utf-8")
    start = (start + namesize + 3) & ~3
    if start + size > len(archive):
        raise ValueError("Invalid cpio body")
    body = archive[start:start + size]
    pos = (start + size + 3) & ~3
    if name == "TRAILER!!!":
        break
    entries += 1
    if name.startswith("ueventd") and name.endswith(".rc"):
        for line_no, line in enumerate(body.decode("utf-8", "replace").splitlines(), 1):
            if "daudio_eng" in line:
                print(f"{name}:{line_no}:{line}")
else:
    raise ValueError("CPIO trailer not found")
print("archive entries scanned:", entries)
