#!/usr/bin/env python3
"""Extract comparison BCM power listener methods using comparison framework."""
import argparse
import hashlib
from pathlib import Path
import subprocess
import tempfile

HASHES = {'odex': '20aa2ec4575bb8637437c4d07ad6716bc7c6858b7edcdc364a9e0f58d01739c9',
          'core': 'cc0dfe0ee6760c992391c66fda229300dbec3c58e17bddf9246c356c6c3e80c6',
          'framework': 'e41fe18503cf742f4c1483cd2b6be68f60812f536aed8b8dad90071e02176f9d'}
BASE = 'com/hkmc/'
METHODS = {"VehicleInfoManager": ["<clinit>(", "getInstance(", "isSupportedInfo(", "getService(", "getBcmManager("], "Service": ["<clinit>("], "bcm/BCMManager": ["<init>(Landroid/content/Context;Lcom/hkmc/bcm/IBCMService;)", "ensureAddListener("], "bcm/IBCMService$Stub": ["asInterface("]}

def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--odex', type=Path, required=True)
    ap.add_argument('--framework', type=Path, required=True)
    ap.add_argument('--extra-framework', type=Path, required=True)
    ap.add_argument('--sdk-lib', type=Path, required=True)
    a = ap.parse_args()
    for name, path in [('odex', a.odex), ('core', a.framework/'core.odex'), ('framework', a.framework/'framework.odex')]:
        if sha(path) != HASHES[name]:
            raise SystemExit('Unexpected '+name+' hash')
        print(name, 'SHA-256', HASHES[name])
    for p in sorted(a.extra_framework.glob('*.odex')):
        print('comparison extra framework', p.name, 'SHA-256', sha(p))
    jars = sorted(a.sdk_lib.rglob('*.jar'))
    if not jars:
        raise SystemExit('SDK jars not found')
    print('Historical comparison-system extraction; current HMD5 calls, permissions, and runtime remain unverified.')
    with tempfile.TemporaryDirectory(prefix='jsapi-unit-compare-') as tmp:
        classes = ','.join('L'+BASE+name+';' for name in METHODS)
        subprocess.run(['java', '-cp', ':'.join(map(str, jars)), 'com.android.tools.smali.baksmali.Main',
                        'deodex', '-a', '17', '-d', str(a.framework), '-d', str(a.extra_framework),
                        '--classes', classes, '-o', tmp, str(a.odex)], check=True)
        for name, methods in METHODS.items():
            data = (Path(tmp)/(BASE+name+'.smali')).read_bytes()
            lines = data.decode().splitlines()
            print('\n'+name+'.smali SHA-256:', hashlib.sha256(data).hexdigest())
            for method in methods:
                starts = [i for i,line in enumerate(lines) if line.startswith('.method ') and ' '+method in line]
                if len(starts) != 1:
                    raise SystemExit(f'Missing or ambiguous method {name}.{method}')
                start=starts[0]; end=lines.index('.end method',start+1)
                print(f'\n--- {method} {start+1}-{end+1} ---')
                for i in range(start,end+1):
                    print(f'{i+1}: {lines[i]}')

if __name__ == '__main__':
    main()
