#!/usr/bin/env python3
"""Reproduce bounded JS download-menu ignition evidence from the original ODEX."""
import argparse
import hashlib
import subprocess
import tempfile
from pathlib import Path

DIGEST = '3405f89cc369d09864ea0e926fc37a78c5ff0dd50adbf508bba0dda81671aaac'
BASE = Path('com/hkmc/system/app/downloadmenu')

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('odex', type=Path)
    parser.add_argument('sdk_lib', type=Path)
    args = parser.parse_args()
    if hashlib.sha256(args.odex.read_bytes()).hexdigest() != DIGEST:
        raise SystemExit('Unexpected ODEX SHA-256')
    jars = sorted(args.sdk_lib.rglob('*.jar'))
    if not jars:
        raise SystemExit('SDK jars missing')
    print('JS V119 ODEX SHA-256:', DIGEST)
    print('Raw API 17 smali: unresolved quick calls remain unresolved.')
    with tempfile.TemporaryDirectory(prefix='jsapi-download-ign-') as tmp:
        classes = ','.join('Lcom/hkmc/system/app/downloadmenu/'+name+';' for name in ('DownloadMenu','DownloadMenu$4','common/Util'))
        subprocess.run(['java','-cp',':'.join(map(str,jars)),'com.android.tools.smali.baksmali.Main','disassemble','-a','17','--allow-odex-opcodes','--classes',classes,'-o',tmp,str(args.odex)],check=True)
        checks = {
            'DownloadMenu': [('->addPowerListener(', 30, 6), ('->removePowerListener(', 16, 6), ('->getIgnStatus(', 12, 30), (' access$300(', 0, 12)],
            'DownloadMenu$4': [(' onIgnitionChanged(', 0, 25)],
            'common/Util': [(' <clinit>(', 0, 52), (' getIgnStatus(', 0, 10), (' setIgnStatus(', 0, 12), (' isSupportClimate(', 0, 27)],
        }
        for name, selections in checks.items():
            path = Path(tmp)/BASE/(name+'.smali')
            data = path.read_bytes(); lines = data.decode().splitlines()
            print('\n'+name+' SHA-256:',hashlib.sha256(data).hexdigest())
            for needle, before, after in selections:
                hits = [i for i,line in enumerate(lines) if needle in line]
                if len(hits) != 1:
                    raise SystemExit(f'Expected one {name}: {needle}, found {len(hits)}')
                index=hits[0]; start=max(0,index-before); end=min(len(lines),index+after+1)
                print('\n---',needle, f'{start+1}-{end}', '---')
                for i in range(start,end): print(f'{i+1}: {lines[i]}')

if __name__ == '__main__': main()
