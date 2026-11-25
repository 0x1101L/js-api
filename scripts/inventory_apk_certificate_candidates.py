#!/usr/bin/env python3
"""Inventory manifest shared UIDs and embedded certificates, without asserting signatures."""
import argparse
import csv
import hashlib
import io
import re
import subprocess
import zipfile
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apks', type=Path, required=True)
    parser.add_argument('--inventory', type=Path, required=True)
    parser.add_argument('--aapt', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    with args.inventory.open(newline='', encoding='utf-8') as stream:
        expected = list(csv.DictReader(stream, delimiter='\t'))
    rows = []
    for entry in expected:
        apk = args.apks / (entry['app'] + '.apk')
        if not apk.is_file():
            raise SystemExit('missing input: ' + str(apk))
        digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        if digest != entry['sha256']:
            raise SystemExit('APK hash mismatch: ' + str(apk))
        result = subprocess.run([str(args.aapt), 'dump', 'xmltree', str(apk), 'AndroidManifest.xml'], capture_output=True, text=True)
        if result.returncode:
            raise SystemExit('manifest read failed: ' + str(apk) + ': ' + result.stderr)
        match = re.search(r'A: android:sharedUserId\([^\n]*?="([^"]+)"', result.stdout)
        uid = match.group(1) if match else ''
        certs = set()
        errors = []
        with zipfile.ZipFile(apk) as archive:
            blocks = [n for n in archive.namelist() if re.fullmatch(r'META-INF/[^/]+\.(?:RSA|DSA|EC)', n, re.I)]
            for name in blocks:
                result = subprocess.run(['openssl', 'pkcs7', '-inform', 'DER', '-print_certs'], input=archive.read(name), capture_output=True)
                if result.returncode:
                    errors.append(name + ':pkcs7-failed')
                    continue
                pems = re.findall(rb'-----BEGIN CERTIFICATE-----.*?-----END CERTIFICATE-----', result.stdout, re.S)
                if not pems:
                    errors.append(name + ':no-certificate')
                for pem in pems:
                    decoded = subprocess.run(['openssl', 'x509', '-outform', 'DER'], input=pem, capture_output=True)
                    if decoded.returncode:
                        errors.append(name + ':x509-failed')
                    else:
                        certs.add(hashlib.sha256(decoded.stdout).hexdigest())
        rows.append([entry['app'], digest, uid, ','.join(sorted(certs)), ','.join(errors) or ('no-signature-block' if not blocks else '')])
    buf = io.StringIO(newline='')
    writer = csv.writer(buf, delimiter='\t', lineterminator='\n')
    writer.writerow(['app', 'apk_sha256', 'manifest_shared_uid', 'embedded_certificate_sha256', 'extraction_status'])
    writer.writerows(rows)
    args.output.write_text(buf.getvalue(), encoding='utf-8')
    print(f'Inventoried {len(rows)} APKs; embedded certificates are not verified signer claims.')


if __name__ == '__main__':
    main()
