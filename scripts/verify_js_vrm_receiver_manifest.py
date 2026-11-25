#!/usr/bin/env python3
"""Inspect the selected receiver and action in the known JS snapshot APK."""
import hashlib
import struct
import sys
import zipfile
from pathlib import Path

EXPECTED = 'f84ef3c336e35960a3858d226beac6da3aacbfbe71af2f675c008562e8311adf'
RECEIVER = 'com.hkmc.telematics.apps.Vrm.Receiver.VrmReceiver'
ACTION = 'com.hkmc.telematics.hscan.utils.intent.action.warn_careless_drv'

def inspect(apk):
    data = apk.read_bytes()
    if hashlib.sha256(data).hexdigest() != EXPECTED:
        raise ValueError('APK hash mismatch')
    with zipfile.ZipFile(apk) as archive:
        b = archive.read('AndroidManifest.xml')
    u16 = lambda p: struct.unpack_from('<H', b, p)[0]
    u32 = lambda p: struct.unpack_from('<I', b, p)[0]
    def length8(p):
        x = b[p]
        return (((x & 127) << 8) | b[p+1], p+2) if x & 128 else (x, p+1)
    def length16(p):
        x = u16(p)
        return (((x & 32767) << 16) | u16(p+2), p+4) if x & 32768 else (x, p+2)
    pos, strings, stack, apps, receivers, matches = u16(2), [], [], [], [], 0
    while pos + 8 <= len(b):
        typ, header, size = struct.unpack_from('<HHI', b, pos)
        if size < 8 or pos + size > len(b):
            raise ValueError('invalid XML chunk')
        if typ == 1:
            for i in range(u32(pos+8)):
                q = pos + u32(pos+20) + u32(pos+header+i*4)
                if u32(pos+16) & 256:
                    _, q = length8(q)
                    n, q = length8(q)
                    strings.append(b[q:q+n].decode('utf-8'))
                else:
                    n, q = length16(q)
                    strings.append(b[q:q+n*2].decode('utf-16le'))
        def string(i):
            return strings[i] if i != 0xffffffff and i < len(strings) else None
        if typ == 0x102:
            name = string(u32(pos+20))
            attrs = {}
            start, width, count = u16(pos+24), u16(pos+26), u16(pos+28)
            for i in range(count):
                q = pos + 16 + start + i*width
                key, raw, dtype, value = string(u32(q+4)), u32(q+8), b[q+15], u32(q+16)
                attrs[key] = string(raw) if raw != 0xffffffff else string(value) if dtype == 3 else bool(value) if dtype == 18 else value
            stack.append((name, attrs))
            if name == 'application':
                apps.append(attrs)
            if name == 'receiver' and attrs.get('name') == RECEIVER:
                receivers.append(attrs)
            if name == 'action' and attrs.get('name') == ACTION and len(stack) >= 3 and stack[-2][0] == 'intent-filter' and stack[-3][0] == 'receiver' and stack[-3][1].get('name') == RECEIVER:
                matches += 1
        if typ == 0x103:
            if not stack or stack[-1][0] != string(u32(pos+20)):
                raise ValueError('invalid XML nesting')
            stack.pop()
        pos += size
    if stack or len(apps) != 1 or len(receivers) != 1 or matches != 1:
        raise ValueError('unexpected manifest structure or receiver/action count')
    print('APK SHA-256:', EXPECTED)
    print('receiver:', RECEIVER)
    print('action in receiver intent-filter:', ACTION)
    for label, attrs in [('application', apps[0]), ('receiver', receivers[0])]:
        print(label, 'explicit attributes:', {key: attrs.get(key, '<not declared>') for key in ('enabled', 'exported', 'permission')})

if __name__ == '__main__':
    if len(sys.argv) != 2:
        raise SystemExit('usage: verify_js_vrm_receiver_manifest.py PATH_TO_APK')
    try:
        inspect(Path(sys.argv[1]))
    except (OSError, ValueError, KeyError, zipfile.BadZipFile, struct.error, UnicodeError) as error:
        raise SystemExit('verification failed: ' + str(error))
