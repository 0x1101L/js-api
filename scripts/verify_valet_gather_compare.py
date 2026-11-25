#!/usr/bin/env python3
"""Reproduce the conditional Valet gather-method mapping; no device access."""
import argparse
import glob
import hashlib
from pathlib import Path
import subprocess
import tempfile

EXPECTED_ODEX = '724a34efe8923dbd6edc0e9fa187ee441427574eb6af043375c7267b5d231cb8'
EXPECTED_CORE = 'cc0dfe0ee6760c992391c66fda229300dbec3c58e17bddf9246c356c6c3e80c6'

def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--odex', type=Path, required=True)
    parser.add_argument('--framework', type=Path, required=True)
    parser.add_argument('--extra-framework', type=Path, required=True)
    parser.add_argument('--sdk-lib', type=Path, required=True)
    args = parser.parse_args()
    if digest(args.odex) != EXPECTED_ODEX or digest(args.framework / 'core.odex') != EXPECTED_CORE:
        raise SystemExit('Input ODEX or comparison core hash differs from the recorded inputs.')
    jars = sorted(glob.glob(str(args.sdk_lib / '**/*.jar'), recursive=True))
    if not jars:
        raise SystemExit('No Android SDK command-line tool jars found.')
    classes = 'Lcom/hkmc/telematics/service/valetmode/util/ValetInfoGather;,Lcom/hkmc/telematics/service/valetmode/util/ValetInfoData;'
    with tempfile.TemporaryDirectory(prefix='jsapi-valet-compare-') as tmp:
        cmd = ['java', '-cp', ':'.join(jars), 'com.android.tools.smali.baksmali.Main', 'deodex', '-a', '17', '-d', str(args.framework), '-d', str(args.extra_framework), '--classes', classes, '-o', tmp, str(args.odex)]
        subprocess.run(cmd, check=True)
        f = Path(tmp) / 'com/hkmc/telematics/service/valetmode/util/ValetInfoGather.smali'
        run = f.read_text().split('.method public run()V', 1)[1].split('.end method', 1)[0]
        a = '->calculateValetData()V'; b = '->addValetLocInfo()V'
        if a not in run or b not in run or run.index(a) >= run.index(b):
            raise SystemExit('Expected conditional method mapping did not reproduce.')
        print('Conditional mapping reproduced: calculateValetData -> addValetLocInfo')
        print('Deodexed file SHA-256:', digest(f))
        print('Comparison framework differs from the app ODEX dependencies; this is not runtime proof.')

if __name__ == '__main__':
    main()
