#!/usr/bin/env python3
"""Inventory selected feature declarations in an ext4 system image.

Usage: python3 scripts/inventory_can_features.py /absolute/path/system.ext4
Only direct /etc/permissions XML files are examined. Static declarations do
not establish active features, loader behavior, or device identity.
"""
import contextlib
import hashlib
import io
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

if len(sys.argv) != 2:
    raise SystemExit(__doc__)
image = Path(sys.argv[1])
helper = Path(__file__).with_name('ext4_inventory.py')
source = helper.read_text().rsplit("walk(2,'/')", 1)[0]
if source == helper.read_text():
    raise ValueError('inventory helper layout changed')
sys.argv = [str(helper), str(image)]
ns = {}
exec(compile(source, str(helper), 'exec'), ns)
with contextlib.redirect_stdout(io.StringIO()) as buf:
    ns['walk'](2, '/')
rows = []
count = 0
for line in buf.getvalue().splitlines():
    number, mode, size, path = line.split('\t', 3)
    if not re.fullmatch(r'/etc/permissions/[^/]+\.xml', path):
        continue
    data = ns['content'](ns['inode'](int(number)))
    root = ET.fromstring(data)
    count += 1
    digest = hashlib.sha256(data).hexdigest()
    for feature in root.iter('feature'):
        name = feature.attrib.get('name', '')
        if 'telematics.can_type' in name or name == 'com.hkmc.software.vcrm':
            rows.append((path, digest, name))
print('path\tfile_sha256\tfeature')
for row in rows:
    print('\t'.join(row))
print(f'Parsed {count} XML files; {len(rows)} selected declarations.', file=sys.stderr)
