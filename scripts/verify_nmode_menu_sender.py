#!/usr/bin/env python3
"""Reproduce the saved N-mode menu excerpt from its JS V119 ODEX, offline."""
import argparse
import glob
import hashlib
from pathlib import Path
import subprocess
import tempfile

ODEX_SHA = '71e7c1299022ee2496f0a34842ecbca9fbff4bca63cd9042397196934d8d74ef'
SMALI_SHA = '51f627a79841eb281af8f1093c6883d91c7f18103f3238b5500dc71d00d09b29'
CLASS = 'Lcom/hkmc/system/app/mymenu/ui/adapter/MyMenuMainViewAdapter;'
REL = 'com/hkmc/system/app/mymenu/ui/adapter/MyMenuMainViewAdapter.smali'

def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--odex', type=Path, required=True)
    ap.add_argument('--sdk-lib', type=Path, required=True)
    ap.add_argument('--excerpt', type=Path, required=True)
    args = ap.parse_args()
    if sha(args.odex) != ODEX_SHA:
        raise SystemExit('Unexpected ODEX hash')
    jars = sorted(glob.glob(str(args.sdk_lib / '**/*.jar'), recursive=True))
    if not jars:
        raise SystemExit('No SDK jars found')
    with tempfile.TemporaryDirectory(prefix='jsapi-nmode-menu-') as tmp:
        subprocess.run(['java', '-cp', ':'.join(jars), 'com.android.tools.smali.baksmali.Main',
                        'disassemble', '-a', '17', '--classes', CLASS, '-o', tmp,
                        str(args.odex)], check=True)
        output = Path(tmp) / REL
        if sha(output) != SMALI_SHA:
            raise SystemExit('Regenerated smali differs from recorded version')
        lines = output.read_text().splitlines()
        excerpt = args.excerpt.read_text()
        if not all(f'{i}: {lines[i-1]}\n' in excerpt for i in range(14247, 14622)):
            raise SystemExit('Saved excerpt differs from regenerated smali')
    print('ODEX hash, complete smali hash and saved excerpt match.')

if __name__ == '__main__':
    main()
