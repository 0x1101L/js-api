#!/usr/bin/env python3
"""Extract the JS N-mode manifest entries for a distance-unit receiver."""
import argparse
import hashlib
from pathlib import Path
from inspect_manifest_axml import decode_manifest

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('apk', type=Path)
a = parser.parse_args()
digest = hashlib.sha256(a.apk.read_bytes()).hexdigest()
expected = '12365dc90b4a7dd5d5093e134740f07777df5fe14ed71bfdc5ad67e39d101ed6'
if digest != expected:
    raise SystemExit('Unexpected APK hash')
print('JS V119 N mode APK SHA-256:', digest)
for tag, line, attrs in decode_manifest(a.apk):
    if tag in ('manifest', 'application', 'receiver', 'intent-filter', 'action', 'data'):
        print(f'{tag}\tline={line}\t{attrs}')
