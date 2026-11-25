#!/usr/bin/env python3
"""Extract comparison-image JS CAN2B table and non-VCRM2 parser dispatch.

Usage: python3 scripts/extract_can2b_js_mapping.py /path/to/deodexed/hscan
The output is static evidence, not proof of vehicle profile selection or traffic.
"""
import csv
import hashlib
import re
import sys
from pathlib import Path

root = Path(sys.argv[1])
table_path = root / 'CanManager/Can2BJSMessage.smali'
parser_path = root / 'CanManager/CarState/can2/can2B/Can2BCsm.smali'
table = table_path.read_text()
parser = parser_path.read_text()

def values(label):
    match = re.search(r':' + label + r'\s+\.array-data\s+\d+\s+(.*?)\.end array-data', table, re.S)
    if not match:
        raise ValueError('missing array ' + label)
    return [int(x, 16) for x in re.findall(r'-?0x[0-9a-f]+(?=[ts]?\s)', match.group(1))]

codes, ids, sizes = (values(x) for x in ('array_108', 'array_120', 'array_14c'))
fields = {int(value, 16): name for name, value in re.findall(r'\.field public static final CANMSG_(\w+)_INDEX:B = 0x([0-9a-f]+)t', table)}
switch = re.search(r':pswitch_data_580\s+\.packed-switch 0x0(.*?)\.end packed-switch', parser, re.S)
if not switch:
    raise ValueError('missing parser switch')
labels = re.findall(r':pswitch_[0-9a-f]+', switch.group(1))
if not (len(codes) == len(ids) == len(sizes) == len(fields) == len(labels) == 40):
    raise ValueError('unexpected table or switch length')
writer = csv.writer(sys.stdout, delimiter='\t', lineterminator='\n')
writer.writerow(['index', 'name', 'function_code', 'can_id_table', 'length', 'parser_calls', 'parser_body', 'duplicate_function_code'])
for i, label in enumerate(labels):
    body = re.search(r'^\s*' + label + r'\s*\n(.*?)(?=^\s*:pswitch_|^\.end method)', parser, re.M | re.S)
    if not body:
        raise ValueError('missing switch body ' + label)
    calls = re.findall(r'->(parse\w+)\(', body.group(1))
    body_status = 'no_parse_call'
    if len(calls) == 1:
        method = re.search(r'^\.method [^\n]*\b' + re.escape(calls[0]) + r'\(\[S\)V\n(.*?)^\.end method', parser, re.M | re.S)
        if method:
            instructions = [line.strip() for line in method.group(1).splitlines() if line.strip() and not line.strip().startswith(('.', '#', ':'))]
            body_status = 'return_only' if instructions == ['return-void'] else 'nonempty'
        else:
            body_status = 'not_found'
    elif len(calls) > 1:
        body_status = 'multiple_calls'
    writer.writerow([i, fields[i], f'{codes[i]:#04x}', f'{ids[i]:#05x}', sizes[i], ','.join(calls) or '-', body_status, 'yes' if codes.count(codes[i]) > 1 else 'no'])
for path in (table_path, parser_path):
    print(f'{hashlib.sha256(path.read_bytes()).hexdigest()}  {path}', file=sys.stderr)
