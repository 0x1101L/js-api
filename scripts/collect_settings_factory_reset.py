#!/usr/bin/env python3
"""Extract two factory-reset paths from the hashed JS V119 Settings ODEX."""
import argparse
import hashlib
from pathlib import Path
import subprocess
import tempfile

HASH = 'd08da5fa8850a7fe384651aafdb7378e93a4f5a11c273ccf4ceddb9f4937023a'
BASE = 'com/android/settings/deviceinfo/'
METHODS = {'ApplicationDefault': ['startFactoryReset(', 'access$1300('],
           'StorageMemory_main': ['startFactoryReset(', 'access$1400(']}

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('odex', type=Path)
parser.add_argument('sdk_lib', type=Path)
args = parser.parse_args()
if hashlib.sha256(args.odex.read_bytes()).hexdigest() != HASH:
    raise SystemExit('Unexpected Settings ODEX hash')
jars = sorted(args.sdk_lib.rglob('*.jar'))
if not jars:
    raise SystemExit('SDK jars not found')
print('JS V119 Settings ODEX SHA-256:', HASH)
print('API 17 raw smali: quickened calls remain unresolved.')
with tempfile.TemporaryDirectory(prefix='jsapi-reset-') as temp:
    classes = ','.join('L' + BASE + name + ';' for name in METHODS)
    subprocess.run(['java', '-cp', ':'.join(map(str, jars)),
                    'com.android.tools.smali.baksmali.Main', 'disassemble', '-a', '17',
                    '--allow-odex-opcodes', '--classes', classes, '-o', temp, str(args.odex)], check=True)
    for name, methods in METHODS.items():
        data = (Path(temp) / (BASE + name + '.smali')).read_bytes()
        lines = data.decode().splitlines()
        print('\n' + name + '.smali SHA-256:', hashlib.sha256(data).hexdigest())
        for method in methods:
            starts = [i for i, line in enumerate(lines) if line.startswith('.method ') and ' ' + method in line]
            if len(starts) != 1:
                raise SystemExit(f'Missing or ambiguous method {name}.{method}')
            start = starts[0]
            end = lines.index('.end method', start + 1)
            print(f'\n--- {method} {start + 1}-{end + 1} ---')
            for i in range(start, end + 1):
                print(f'{i + 1}: {lines[i]}')
