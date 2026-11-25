#!/usr/bin/env python3
"""Extract JS V119 climate temperature callback and cache from original ODEX."""
import argparse
import hashlib
from pathlib import Path
import subprocess
import tempfile

DIGEST = 'f07d835fb159b27ee11107efb772ca77b7d3947b75b1883553eee8026bd95ed4'
BASE = 'com/hkmc/telematics/service/apps/climate/'
METHODS = {
    'ClimateManager': ['<init>(', 'access$602(', 'access$802(', 'access$1402(', 'access$1602(', 'getOutsideTemp(', 'getDriverTemp('],
    'ClimateManager$2': ['onAllTemperatureChanged('],
}

def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('odex', type=Path)
    ap.add_argument('sdk_lib', type=Path)
    args = ap.parse_args()
    if hashlib.sha256(args.odex.read_bytes()).hexdigest() != DIGEST:
        raise SystemExit('Unexpected ODEX SHA-256')
    jars = sorted(args.sdk_lib.rglob('*.jar'))
    if not jars:
        raise SystemExit('SDK jars not found')
    print('JS V119 Climate ODEX SHA-256:', DIGEST)
    print('API 17 raw smali. Quickened calls and fields remain unresolved.')
    with tempfile.TemporaryDirectory(prefix='jsapi-gauge-data-') as tmp:
        classes = ','.join(f'L{BASE}{name};' for name in METHODS)
        subprocess.run(['java', '-cp', ':'.join(map(str, jars)), 'com.android.tools.smali.baksmali.Main',
                        'disassemble', '-a', '17', '--allow-odex-opcodes', '--classes', classes,
                        '-o', tmp, str(args.odex)], check=True)
        for name, methods in METHODS.items():
            data = (Path(tmp) / f'{BASE}{name}.smali').read_bytes()
            lines = data.decode().splitlines()
            print(f'\n{name}.smali SHA-256: {hashlib.sha256(data).hexdigest()}')
            for method in methods:
                starts = [i for i, line in enumerate(lines) if line.startswith('.method ') and ' ' + method in line]
                if len(starts) != 1:
                    raise ValueError(f'Expected one {name}.{method}: {starts}')
                start = starts[0]
                end = lines.index('.end method', start + 1)
                print(f'\n--- {method} {start+1}-{end+1} ---')
                for i in range(start, end + 1):
                    print(f'{i+1}: {lines[i]}')

if __name__ == '__main__':
    main()
