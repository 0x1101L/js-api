#!/usr/bin/env python3
"""Find a narrow class of obvious invocation type mismatches in saved excerpts.

This is a local syntactic screen, not a Dalvik verifier or proof of correctness.
Only direct object assignments within twelve preceding lines and ordinary
two-register virtual calls with one primitive argument are considered.
"""
import argparse
import hashlib
from pathlib import Path
import re

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('evidence_dir', type=Path)
args = parser.parse_args()
files = sorted(p for p in args.evidence_dir.glob('js_*compare*.txt')
               if p.name != 'js_compare_type_screen_2026-11-22.txt')
if not files:
    raise SystemExit('No matching comparison excerpts')
call = re.compile(r'invoke-virtual \{(v\d+), (v\d+)\}, (L[^;]+;)->([^\(]+)\(([ZIFBCS])\)')
print('Scope: saved js_*compare*.txt excerpts; local object-to-primitive screen only')
print('Not checked: control-flow type merge, subtype, ranges, wide args, other instructions or unsaved code')
count = 0
for path in files:
    data = path.read_bytes()
    print('FILE', path.name, hashlib.sha256(data).hexdigest())
    lines = data.decode().splitlines()
    for index, line in enumerate(lines):
        match = call.search(line)
        if not match:
            continue
        register = match.group(2)
        for prior in reversed(lines[max(0, index - 12):index]):
            if '.method ' in prior or re.search(r':(?:cond_|goto_|pswitch_)', prior):
                break
            object_write = re.search(r'\b(iget-object|sget-object|new-instance|const-string|move-result-object)\s+' + register + r'\b', prior)
            if object_write:
                count += 1
                print(f'CANDIDATE {path.name}:{index + 1} object={register} target={match.group(3)}->{match.group(4)} primitive={match.group(5)}')
                print('  source:', prior.strip())
                print('  call:  ', line.strip())
                break
            any_write = re.search(r'\b(?:move\S*|iget\S*|sget\S*|const\S*|new-\S+|[a-z]+-to-[a-z]+)\s+' + register + r'\b', prior)
            if any_write:
                break
print('FILES', len(files), 'CANDIDATES', count)
