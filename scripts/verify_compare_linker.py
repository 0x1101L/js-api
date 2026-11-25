#!/usr/bin/env python3
"""Recheck recorded linker facts using the comparison ext4 image, without a device."""
import contextlib
import hashlib
import io
import runpy
import struct
import sys
from pathlib import Path

IMAGE_SHA = 'b67e593dac04b4102a06d0f8eb2a5208724cf1a90243b7b150e55a0ca67dafda'
LINKER_SHA = '397ce346cf485a987b83c88485f31d53071f05404d487142d40da194d6146032'


def digest_file(path):
    h = hashlib.sha256()
    with path.open('rb') as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b''):
            h.update(block)
    return h.hexdigest()


def require(condition, message):
    if not condition:
        raise ValueError(message)


def main():
    if len(sys.argv) != 2:
        raise SystemExit('usage: verify_compare_linker.py <comparison-system.ext4>')
    image = Path(sys.argv[1]).resolve(strict=True)
    require(digest_file(image) == IMAGE_SHA, 'comparison image SHA-256 mismatch')
    reader = Path(__file__).with_name('ext4_inventory.py')
    inventory = io.StringIO()
    original_args = sys.argv[:]
    try:
        sys.argv = [str(reader), str(image)]
        with contextlib.redirect_stdout(inventory):
            scope = runpy.run_path(str(reader))
        lines = inventory.getvalue().splitlines()
        require('94\t100755\t63176\t/bin/linker' in lines,
                'expected linker inode/path not found in inventory')
        data = scope['content'](scope['inode'](94))
    finally:
        sys.argv = original_args
        if 'scope' in locals():
            scope['f'].close()
    require(hashlib.sha256(data).hexdigest() == LINKER_SHA, 'linker SHA-256 mismatch')
    checks = [(0x4bd4, 0x4974, 0x19fbc), (0x4bd8, 0x49b0, 0x19fbc),
              (0x4bdc, 0x49ba, 0x19fbc), (0x4be0, 0x49ce, 0x19fbc),
              (0x4be4, 0x49d8, 0xc57c), (0x4be8, 0x49e2, 0xc58c),
              (0x51f0, 0x51dc, 0xfa5c), (0x45d0, 0x41b0, 0x10218),
              (0x3bc0, 0x37ea, 0x10868), (0x3bc8, 0x381e, 0xfa38)]
    for literal, instruction, expected in checks:
        target = (instruction + 4 + struct.unpack_from('<I', data, literal)[0]) & 0xffffffff
        require(target == expected, f'PC-relative mismatch at {instruction:#x}')
    require(data[0xc57c:0xc58b] == b'LD_LIBRARY_PATH', 'library path name mismatch')
    require(data[0xc58c:0xc597] == b'LD_PRELOAD\0', 'preload name mismatch')
    require(data[0xc5ac:0xc5af] == b' :\0', 'preload delimiter mismatch')
    require(struct.unpack_from('<III', data, 0xea38) == (0xc5c7, 0xc5d3, 0),
            'default search pointer table mismatch')
    require(data[0xc5c7:0xc5df] == b'/vendor/lib\0/system/lib\0',
            'default library search paths mismatch')
    print('OK: comparison image and linker hashes, path, 10 address references,')
    print('    preload names/delimiters and default library path pointers.')
    print('Static byte checks only; they do not establish vehicle runtime behavior.')


if __name__ == '__main__':
    main()
