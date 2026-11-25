#!/usr/bin/env python3
"""Check a specific CAN2A comparison-image table and parser mapping.

Usage: python3 scripts/verify_can2a_vcrm2_mapping.py /path/to/deodexed/hscan
This checks source structure only; it neither emulates nor accesses a vehicle.
"""
import hashlib
import re
import sys
from pathlib import Path

if len(sys.argv) != 2:
    raise SystemExit(__doc__)
root = Path(sys.argv[1])
table_path = root / 'CanManager/Can2A20Message.smali'
parser_path = root / 'CanManager/CarState/can2/can2A/Can2ACsm.smali'
table = table_path.read_text(encoding='utf-8')
parser = parser_path.read_text(encoding='utf-8')

def array(label):
    match = re.search(r':' + re.escape(label) + r'\s*\n\s*\.array-data\s+\d+\s*\n(.*?)\.end array-data', table, re.S)
    if not match:
        raise ValueError('array missing: ' + label)
    return [int(v, 16) for v in re.findall(r'0x([0-9a-f]+)[ts]?', match.group(1))]

codes, ids, lengths = (array(x) for x in ('array_3c4', 'array_3f0', 'array_444'))
assert len(codes) == len(ids) == len(lengths) == 79
for index, code, can_id in [(1, 0x07, 0x549), (3, 0x09, 0x541)]:
    assert (codes[index], ids[index], lengths[index]) == (code, can_id, 8)
    assert [i for i, value in enumerate(codes) if value == code] == [index]
match = re.search(r':pswitch_data_422\s+\.packed-switch 0x0(.*?)\.end packed-switch', parser, re.S)
assert match
labels = re.findall(r':pswitch_[0-9a-f]+', match.group(1))
assert labels[:4] == [':pswitch_54', ':pswitch_67', ':pswitch_7a', ':pswitch_87']
for label, method in [('pswitch_67', 'parseACU13'), ('pswitch_87', 'parseC_STS')]:
    match = re.search(r'^\s*:' + label + r'\s*\n(.*?)(?=^\s*:pswitch_|^\.end method)', parser, re.M | re.S)
    assert match and '->' + method + '(' in match.group(1)
# Also check the normal CAN2B VCRM2 dispatch, which the ordinary initial
# selection can choose. Manager/profile and runtime selection are separate.
parser2b_path = root / 'CanManager/CarState/can2/can2B/Can2BCsm.smali'
parser2b = parser2b_path.read_text(encoding='utf-8')
match = re.search(r':pswitch_data_4f0\s+\.packed-switch 0x0(.*?)\.end packed-switch', parser2b, re.S)
assert match
labels2b = re.findall(r':pswitch_[0-9a-f]+', match.group(1))
assert labels2b[:4] == [':pswitch_3f', ':pswitch_5e', ':pswitch_6c', ':pswitch_93']
for label, method in [('pswitch_5e', 'parseBAT11'), ('pswitch_93', 'parseCGW1')]:
    match = re.search(r'^\s*:' + label + r'\s*\n(.*?)(?=^\s*:pswitch_|^\.end method)', parser2b, re.M | re.S)
    assert match and '->' + method + '(' in match.group(1)
print('PASS: normal CAN2B VCRM2 switch maps index 1 to BAT11 and index 3 to CGW1.')
for path in (table_path, parser_path, parser2b_path):
    print(hashlib.sha256(path.read_bytes()).hexdigest(), path)
print('PASS: 79 entries; codes 07 and 09 select switch indices 1 and 3; parser branches match recorded evidence.')
print('Scope: static comparison source only; no initialization, vehicle access or runtime tested.')
