#!/usr/bin/env python3
"""Print selected init references from a legacy Android boot image, read-only."""
import gzip
import hashlib
import struct
import sys
from pathlib import Path

path = Path(sys.argv[1])
with path.open('rb') as image:
    header = image.read(64)
    if header[:8] != b'ANDROID!':
        raise ValueError('Not a legacy Android boot image')
    kernel_size = struct.unpack_from('<I', header, 8)[0]
    ramdisk_size = struct.unpack_from('<I', header, 16)[0]
    page = struct.unpack_from('<I', header, 36)[0]
    if not page or not ramdisk_size:
        raise ValueError('Invalid page or ramdisk size')
    image.seek(page + ((kernel_size + page - 1) // page) * page)
    compressed = image.read(ramdisk_size)
    if len(compressed) != ramdisk_size:
        raise ValueError('Truncated ramdisk')
data = gzip.decompress(compressed)
print('image:', path)
print('ramdisk sha256:', hashlib.sha256(compressed).hexdigest())
pos = 0
count = 0
while pos + 110 <= len(data):
    header = data[pos:pos + 110]
    if header[:6] not in (b'070701', b'070702'):
        raise ValueError(f'Unexpected cpio header at {pos}')
    fields = [int(header[6 + 8 * i:14 + 8 * i], 16) for i in range(13)]
    size, namesize = fields[6], fields[11]
    start = pos + 110
    name = data[start:start + namesize - 1].decode('utf-8')
    start = (start + namesize + 3) & ~3
    if start + size > len(data):
        raise ValueError(f'Truncated cpio entry: {name}')
    body = data[start:start + size]
    pos = (start + size + 3) & ~3
    if name == 'TRAILER!!!':
        break
    count += 1
    if name.endswith(('.rc', '.sh')) or name == 'default.prop':
        for number, line in enumerate(body.decode('utf-8', errors='replace').splitlines(), 1):
            if any(word in line.lower() for word in ('bootclasspath', 'swverify', 'nemesis', 'ld_preload', 'init.preload', 'init.factory')):
                print(f'{name}:{number}:{line}')
else:
    raise ValueError('CPIO trailer not found')
print('archive entries scanned:', count)
