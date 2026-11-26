#!/usr/bin/env python3
"""Check a comparison framework manifest for ignition broadcast protection."""
import argparse
import hashlib
from pathlib import Path
from inspect_manifest_axml import decode_manifest

EXPECTED = 'ed6ab5a596e1b3c642cdaff73dcf14fd00e22aff7075a22eec33d347bfad2cd1'
ACTIONS = ('com.hkmc.intent.action.SYSTEM_STATE_IGN1_ON', 'com.hkmc.intent.action.SYSTEM_STATE_IGN1_OFF')
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('framework', type=Path)
a = parser.parse_args()
digest = hashlib.sha256(a.framework.read_bytes()).hexdigest()
if digest != EXPECTED:
    raise SystemExit('Unexpected comparison framework hash')
names = [attrs.get('name') for tag, _, attrs in decode_manifest(a.framework) if tag == 'protected-broadcast']
if any(not isinstance(n, str) or n.startswith('type=') for n in names):
    raise SystemExit('Unresolved protected-broadcast name')
print('Preserved comparison framework SHA-256:', digest)
print('Protected broadcasts:', len(names))
for action in ACTIONS: print(action, 'present' if action in names else 'absent')
print('Only this comparison APK is covered; current HMD5 runtime policy is unverified.')
