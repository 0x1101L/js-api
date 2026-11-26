#!/usr/bin/env python3
"""Check preserved JS profile and comparison framework declarations offline."""
import argparse
import hashlib
from pathlib import Path
from inspect_manifest_axml import decode_manifest
from inventory_nmode_manifest_protection import ACTIONS

PROFILE_HASH = '1bb1bab9ed9537acbdf6ba95d599d9f3c8c6d0a396959f52cd7ddbf281e91f5a'
FRAMEWORK_HASH = 'ed6ab5a596e1b3c642cdaff73dcf14fd00e22aff7075a22eec33d347bfad2cd1'
PROP = 'ro.product.opt.performancemode'

def digest(p):
    return hashlib.sha256(p.read_bytes()).hexdigest()

def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--js-profile', type=Path, required=True)
    ap.add_argument('--comparison-profile', type=Path, required=True)
    ap.add_argument('--comparison-framework', type=Path, required=True)
    a = ap.parse_args()
    for p, expected in ((a.js_profile, PROFILE_HASH), (a.comparison_profile, PROFILE_HASH), (a.comparison_framework, FRAMEWORK_HASH)):
        if digest(p) != expected:
            raise SystemExit(f'Unexpected input SHA-256: {p}')
    lines = a.js_profile.read_text().splitlines()
    matches = [(i, s) for i, s in enumerate(lines, 1) if s.strip().startswith(PROP + '=')]
    if matches != [(18, PROP + '=true')]:
        raise SystemExit(f'Unexpected profile property entries: {matches!r}')
    names = [attrs.get('name') for tag, _, attrs in decode_manifest(a.comparison_framework) if tag == 'protected-broadcast']
    if any(not isinstance(n, str) or n.startswith('type=') for n in names):
        raise SystemExit('Unresolved protected-broadcast name')
    print('JS profile SHA-256', PROFILE_HASH)
    print('comparison JS profile SHA-256', PROFILE_HASH)
    print('profile line 18:', matches[0][1])
    print('comparison framework-res.apk SHA-256', FRAMEWORK_HASH)
    print('comparison framework protected-broadcast declarations:', len(names))
    for action in ACTIONS:
        print(f'{action}\t{"present" if action in names else "absent"}')
    print('Static files only; live properties and current HMD5 behavior remain unverified.')

if __name__ == '__main__':
    main()
