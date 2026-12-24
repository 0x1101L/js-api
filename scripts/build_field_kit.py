#!/usr/bin/env python3
"""서명된 Tester·Consumer를 만들고, 만들어 둔 Dashboard APK와 함께 실차 확인 묶음을 만든다. adb를 쓰지 않는다."""
import argparse
import datetime
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parent.parent
TOOLCHAINS = ROOT.parent / 'toolchains'
SIGNER = 'c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8'
PACKAGES = {'tester': 'org.jsapi.tester', 'consumer': 'org.jsapi.tester.consumer',
            'dashboard': 'com.veloster.dashboard', 'rollback': 'com.veloster.dashboard'}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--dashboard', required=True, type=Path)
    parser.add_argument('--dashboard-source', required=True, help='빌드에 쓴 소스 설명')
    parser.add_argument('--rollback', required=True, type=Path)
    parser.add_argument('--rollback-source', required=True)
    parser.add_argument('--runbook', type=Path, help='묶음에 넣을 절차서. @KIT@, @KITPATH@, @APKS@ 자리를 채운다')
    parser.add_argument('--signing', type=Path, default=ROOT / 'build/signing-input', help='platform.pk8/x509.pem 폴더')
    parser.add_argument('--build-tools', type=Path, default=Path.home() / 'Library/Android/sdk/build-tools/35.0.0')
    parser.add_argument('--tester', type=Path, help='이미 만든 서명 Tester를 다시 쓸 때')
    parser.add_argument('--consumer', type=Path, help='이미 만든 서명 Consumer를 다시 쓸 때')
    args = parser.parse_args()
    env = dict(os.environ, JAVA_HOME=str(TOOLCHAINS / 'jdk-17.0.21+9/Contents/Home'))
    stamp = datetime.datetime.now().strftime('%Y%m%d-%H%M%S')
    handoff = ROOT / 'handoff'

    def run(*command):
        return subprocess.run([str(c) for c in command], env=env, check=True, text=True, stdout=subprocess.PIPE).stdout

    def verify(role, apk):
        result = run(args.build_tools / 'apksigner', 'verify', '--min-sdk-version', '17', '--verbose', '--print-certs', apk)
        if ('Verified using v1 scheme (JAR signing): true' not in result
                or re.findall(r'^Signer #\d+ certificate SHA-256 digest: ([0-9a-f]{64})$', result, re.M) != [SIGNER]):
            raise SystemExit('서명이 다릅니다: %s' % apk)
        badge = run(args.build_tools / 'aapt', 'dump', 'badging', apk)
        found = re.search(r"package: name='([^']+)' versionCode='(\d*)' versionName='([^']*)'", badge)
        if found.group(1) != PACKAGES[role]:
            raise SystemExit('패키지가 다릅니다: %s' % apk)
        return {'role': role, 'file': apk.name, 'sha256': hashlib.sha256(apk.read_bytes()).hexdigest(),
                'bytes': apk.stat().st_size, 'package': found.group(1), 'versionCode': int(found.group(2) or 0),
                'versionName': found.group(3), 'signer_sha256': SIGNER, 'signature': 'APK V1, 공개 AOSP platform 시험키'}

    files = subprocess.run(['git', '-C', str(ROOT), 'ls-files', '-co', '--exclude-standard', 'apps', 'library', 'probes'],
                           check=True, stdout=subprocess.PIPE, text=True).stdout.split('\n')
    tree = hashlib.sha256()
    for name in sorted(n for n in files if n and (ROOT / n).is_file()):
        tree.update((hashlib.sha256((ROOT / name).read_bytes()).hexdigest() + '  ' + name + '\n').encode())
    head = run('git', '-C', ROOT, 'rev-parse', 'HEAD').strip()
    dirty = run('git', '-C', ROOT, 'status', '--porcelain', '--', 'apps', 'library', 'probes').strip()
    source = 'js-api %s%s (apps·library·probes 파일 목록 해시 %s)' % (head, ' + 커밋 안 된 변경' if dirty else '', tree.hexdigest())

    apks = {'tester': args.tester, 'consumer': args.consumer}
    if not (args.tester and args.consumer):
        (ROOT / 'build/tmp').mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(prefix='field-kit-', dir=ROOT / 'build/tmp') as temporary:
            work = Path(temporary)
            subprocess.run(['sh', str(ROOT / 'apps/hscan-tester/build.sh'), str(work / 'tester.apk'), str(work / 'consumer.apk')],
                           env=env, check=True, stdout=subprocess.DEVNULL)
            for role in ('tester', 'consumer'):
                # 다시 서명하면 이전 일회용 서명은 사라진다.
                signed = work / (role + '-aosp.apk')
                run(args.build_tools / 'apksigner', 'sign', '--key', args.signing / 'platform.pk8', '--cert', args.signing / 'platform.x509.pem',
                    '--min-sdk-version', '17', '--v1-signer-name', 'CERT', '--v1-signing-enabled', 'true', '--v2-signing-enabled', 'false',
                    '--v3-signing-enabled', 'false', '--v4-signing-enabled', 'false', '--out', signed, work / (role + '.apk'))
                run(args.build_tools / 'zipalign', '-c', '4', signed)
                verify(role, signed)
            for role in ('tester', 'consumer'):
                apks[role] = handoff / ('js-api-hmd5-%s-aosp-%s.apk' % (role, stamp))
                os.link(work / (role + '-aosp.apk'), apks[role])
    apks.update(dashboard=args.dashboard, rollback=args.rollback)
    sources = {'tester': source, 'consumer': source, 'dashboard': args.dashboard_source, 'rollback': args.rollback_source}
    entries = [dict(verify(role, path.resolve()), source=sources[role]) for role, path in apks.items()]
    if entries[3]['versionCode'] <= entries[2]['versionCode']:
        raise SystemExit('되돌리기용 versionCode가 시험용보다 높아야 합니다')

    kit = handoff / ('field-kit-' + stamp)
    kit.mkdir()
    for path in apks.values():
        shutil.copy2(path, kit / path.name)
    shutil.copy2(ROOT / 'scripts/field_session.py', kit)
    if args.runbook:
        table = '| 용도 | 파일 | 버전 | SHA-256 |\n|---|---|---|---|\n' + '\n'.join(
            '| %(role)s | `%(file)s` | %(versionCode)d | `%(sha256)s` |' % entry for entry in entries)
        table += '\n\n네 개 모두 공개 AOSP platform 시험키로 V1 서명했다. 인증서 SHA-256 `%s`' % SIGNER
        text = args.runbook.read_text(encoding='utf-8')
        for mark, value in (('@KITPATH@', str(kit)), ('@KIT@', kit.name), ('@APKS@', table)):
            text = text.replace(mark, value)
        (kit / '절차서.md').write_text(text, encoding='utf-8')
    (kit / 'manifest.json').write_text(json.dumps({'built_at': stamp, 'vehicle_tested': False, 'apks': entries},
                                                  ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    (kit / 'SHA256SUMS').write_text(''.join('%s  %s\n' % (hashlib.sha256(p.read_bytes()).hexdigest(), p.name)
                                            for p in sorted(kit.iterdir())), encoding='utf-8')
    archive = shutil.make_archive(str(kit), 'zip', handoff, kit.name)
    for entry in entries:
        print('%(role)s  v%(versionCode)d  %(sha256)s  %(file)s' % entry)
    print('묶음: %s  %s' % (hashlib.sha256(Path(archive).read_bytes()).hexdigest(), archive))


if __name__ == '__main__':
    main()
