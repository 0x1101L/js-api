#!/usr/bin/env python3
"""Inventory one variant broadcast in the previously selected JS snapshot."""
import argparse
import csv
import hashlib
from pathlib import Path
from inspect_manifest_axml import decode_manifest
from inventory_reverse_broadcast_actions import EXCLUDED

ACTION = 'com.hkmc.intent.action.AV_VARIANT_CODING_CHANGED'

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('odex_dir', type=Path)
    parser.add_argument('apk_dir', type=Path)
    parser.add_argument('odex_hashes', type=Path)
    parser.add_argument('apk_hashes', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    with args.odex_hashes.open(encoding='utf-8', newline='') as f:
        expected_odex = {Path(row['snapshot_path']).stem: (int(row['size']), row['sha256']) for row in csv.DictReader(f, delimiter='\t')}
    with args.apk_hashes.open(encoding='utf-8', newline='') as f:
        expected_apk = {row['app']: row['sha256'] for row in csv.DictReader(f, delimiter='\t')}
    odex_files = {p.stem: p for p in args.odex_dir.glob('*.odex') if p.stem not in EXCLUDED}
    apks = {p.stem: p for p in args.apk_dir.glob('*.apk') if p.stem not in EXCLUDED}
    if len(odex_files) != 70 or set(odex_files) != set(apks):
        raise SystemExit('selected APK/ODEX sets differ or do not contain 70 apps')
    rows=[]
    for app, odex in sorted(odex_files.items()):
        data=odex.read_bytes(); digest=hashlib.sha256(data).hexdigest()
        apk=apks[app]; adigest=hashlib.sha256(apk.read_bytes()).hexdigest()
        if expected_odex.get(app)!=(len(data),digest) or expected_apk.get(app)!=adigest:
            raise SystemExit(f'snapshot hash mismatch: {app}')
        declarations=[attrs.get('name') for tag, _, attrs in decode_manifest(apk) if tag=='protected-broadcast']
        if any(not isinstance(name,str) or name.startswith('type=') for name in declarations):
            raise SystemExit(f'unresolved protected-broadcast: {app}')
        rows.append((app,digest,adigest,'yes' if ACTION.encode() in data else 'no','yes' if ACTION in declarations else 'no'))
    with args.output.open('w',encoding='utf-8',newline='') as f:
        writer=csv.writer(f,delimiter='\t',lineterminator='\n'); writer.writerow(('app','odex_sha256','apk_sha256','action_string','protected_broadcast'));writer.writerows(rows)
    print('verified',len(rows),'string_matches',sum(x[3]=='yes' for x in rows),'protected_declarations',sum(x[4]=='yes' for x in rows))

if __name__=='__main__': main()
