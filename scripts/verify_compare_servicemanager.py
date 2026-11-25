#!/usr/bin/env python3
"""Verify comparison service-manager byte evidence; no code is executed."""
import contextlib
import hashlib
import io
import runpy
import struct
import sys
from pathlib import Path

IMAGE_SHA = 'b67e593dac04b4102a06d0f8eb2a5208724cf1a90243b7b150e55a0ca67dafda'
BINARY_SHA = '8ad842f4e82070b3a8ba57bc71a8e3c4d1ebd22fb6a0325218edf8b553fb14ff'

def main():
    if len(sys.argv) != 2:
        raise SystemExit('usage: verify_compare_servicemanager.py <comparison-system.ext4>')
    image = Path(sys.argv[1]).resolve(strict=True)
    with image.open('rb') as f:
        image_hash = hashlib.file_digest(f, 'sha256').hexdigest()
    if image_hash != IMAGE_SHA:
        raise ValueError('comparison image SHA-256 mismatch')
    reader = Path(__file__).with_name('ext4_inventory.py')
    old = sys.argv[:]
    try:
        sys.argv = [str(reader), str(image)]
        with contextlib.redirect_stdout(io.StringIO()) as inventory:
            scope = runpy.run_path(str(reader))
        if '158\t100755\t9620\t/bin/servicemanager' not in inventory.getvalue().splitlines():
            raise ValueError('expected service manager inode/path not found')
        data = scope['content'](scope['inode'](158))
    finally:
        sys.argv = old
        if 'scope' in locals():
            scope['f'].close()
    if hashlib.sha256(data).hexdigest() != BINARY_SHA:
        raise ValueError('binary SHA-256 mismatch')
    checks = {
        0x8d0: '2de9f341d0f10104134f064638bf0024b0f57a7f08bf44f00104',
        0x8f4: '7cb90d4d7d446059864205d1291940464968fff7c1ff20b90834a02cf3d1002000e0012001',
        0x9a0: '006958b930460949fff77ceea1f5c032a2f52e71b1f57a7f38bf0024',
        0xa08: 'b9f1000f64d17f2a62d85846fff75cff40b9',
        0xb8c: '02a9204600f006fc029a6b6901463846fff7f0fe',
        0xbae: '02a9204600f0f5fb8246204600f019fc8146204600f0cbfb6a6951460092029a031c384618bf012301934b46fff7fbfe',
    }
    for address, encoded in checks.items():
        expect = bytes.fromhex(encoded)
        if data[address:address + len(expect)] != expect:
            raise ValueError(f'instruction bytes mismatch at {address:#x}')
    table = 0x8fc + struct.unpack_from('<I', data, 0x92c)[0]
    if table != 0x2de0:
        raise ValueError('table address mismatch')
    names = []
    for i in range(20):
        uid, addr = struct.unpack_from('<II', data, 0x1de0 + i * 8)
        end = data.index(b'\0', addr)
        names.append((uid, data[addr:end].decode('ascii')))
    if (1000, 'com.hkmc.micom.system') in names or any(name == 'com.hkmc.micom.system' for _, name in names):
        raise ValueError('unexpected OEM service in exception table')
    for uid, name in names:
        print(f'{uid}\t{name}')
    print('OK: image, service manager, selected instruction bytes and 20-entry table')
    print('Static bytes only: device access and SELinux are not established.')

if __name__ == '__main__':
    main()
