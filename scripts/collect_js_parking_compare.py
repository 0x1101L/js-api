#!/usr/bin/env python3
"""Reproduce a conditional deodex of JS parking-brake data handling."""
import argparse
import hashlib
from pathlib import Path
import subprocess
import tempfile

EXPECTED = {
    'app': '724a34efe8923dbd6edc0e9fa187ee441427574eb6af043375c7267b5d231cb8',
    'core.odex': 'cc0dfe0ee6760c992391c66fda229300dbec3c58e17bddf9246c356c6c3e80c6',
    'framework.odex': 'e41fe18503cf742f4c1483cd2b6be68f60812f536aed8b8dad90071e02176f9d',
}
BASE = 'com/hkmc/telematics/service/'
METHODS = {
    'safetyAndSecurity/Mgr/AACN/AACNDataPicker': ['getParkingBreakState(', 'updateAfterAccidentStatus(', 'updateBeforeAccidentStatus('],
    'util/HSCanApis': ['getParkBreak('],
    'safetyAndSecurity/Mgr/AACN/entity/AccidentStatus': ['getParkingBrakeStatus(', 'setParkingBrakeStatus('],
}

def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--odex', type=Path, required=True)
    parser.add_argument('--framework', type=Path, required=True)
    parser.add_argument('--sdk-lib', type=Path, required=True)
    args = parser.parse_args()
    for label, path in [('app', args.odex), ('core.odex', args.framework/'core.odex'), ('framework.odex', args.framework/'framework.odex')]:
        actual = digest(path)
        if actual != EXPECTED[label]:
            raise SystemExit('Unexpected ' + label + ' SHA-256: ' + actual)
        print(label, actual)
    for path in sorted(args.framework.glob('*.odex')):
        print('comparison framework', path.name, digest(path))
    jars = sorted(args.sdk_lib.rglob('*.jar'))
    if not jars:
        raise SystemExit('SDK libraries not found')
    print('Historical comparison-framework resolution; current HMD5 behavior remains unverified.')
    with tempfile.TemporaryDirectory(prefix='jsapi-parking-compare-') as temp:
        classes = ','.join('L'+BASE+name+';' for name in METHODS)
        command = ['java', '-cp', ':'.join(map(str, jars)), 'com.android.tools.smali.baksmali.Main',
                   'deodex', '-a', '17', '-d', str(args.framework), '--classes', classes,
                   '-o', temp, str(args.odex)]
        subprocess.run(command, check=True)
        for name, methods in METHODS.items():
            path = Path(temp)/(BASE+name+'.smali')
            lines = path.read_text().splitlines()
            print('\nCLASS', name, 'SHA-256', digest(path))
            for method in methods:
                starts = [i for i, line in enumerate(lines) if line.startswith('.method ') and ' '+method in line]
                if len(starts) != 1:
                    raise SystemExit('Missing or ambiguous method: '+name+'.'+method)
                start = starts[0]
                end = lines.index('.end method', start+1)
                print('\nMETHOD', method, f'{start+1}-{end+1}')
                if method in ('updateAfterAccidentStatus(', 'updateBeforeAccidentStatus('):
                    hits = [i for i in range(start, end+1) if '->getParkingBreakState(' in lines[i]]
                    if len(hits) != 1:
                        raise SystemExit('Expected exactly one parking-brake call in '+method)
                    lo, hi = max(start, hits[0]-2), min(end, hits[0]+4)
                else:
                    lo, hi = start, end
                for index in range(lo, hi+1):
                    print(f'{index+1:04d} {lines[index]}')

if __name__ == '__main__':
    main()
