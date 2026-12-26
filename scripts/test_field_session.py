#!/usr/bin/env python3
"""field_session.py를 가짜 adb로 시험한다. 실제 adb나 기기는 쓰지 않는다."""
import gzip
import hashlib
import json
import os
from pathlib import Path
import signal
import stat
import subprocess
import sys
import tempfile
import time
import unittest
import zipfile

ROOT = Path(__file__).resolve().parent.parent
SCRIPT = ROOT / 'scripts' / 'field_session.py'

FAKE = r'''#!%s
import os, re, shutil, sys, time
from pathlib import Path
state = Path(os.environ['FAKE_STATE'])
args = sys.argv[1:]
if args[:1] == ['-s']:
    args = args[2:]
with open(state / 'calls.txt', 'a') as out:
    out.write(' '.join(args) + '\n')
def send(data):
    sys.stdout.buffer.write(data); sys.stdout.flush()
drop = state / 'drop'
if drop.exists() and args[0] not in ('devices', 'version'):
    left = int(drop.read_text())
    drop.unlink() if left <= 1 else drop.write_text(str(left - 1))
    send(b'error: closed\n'); sys.exit(1)
if args[0] == 'version':
    send(b'Android Debug Bridge version 1.0.41\n')
elif args[0] == 'devices':
    locked = state / 'unauthorized'
    send(b'List of devices attached\nSECRETSERIAL\t' + (b'unauthorized' if locked.exists() else b'device') + b'\n')
    if locked.exists(): locked.unlink()
elif args[0] == 'exec-out':
    send(b'error: closed\n'); sys.exit(1)
elif args[0] == 'logcat':
    send(b'12-25 10:00:00.000  1  1 I JSAPI_FIELD: FIELD v=1 t=5 step=IDLE trace=RECORDING bytes=9 dropped=0 files=1 hscan=OK nmode=OK micom=PERMISSION_DENIED ignition=OK pgs=OK dct=NOT_RECEIVED available=3/40\r\n')
    time.sleep(0.3)
elif args[0] == 'install':
    name = Path(args[-1]).name
    package = {'t.apk': 'org.jsapi.tester', 'c.apk': 'org.jsapi.tester.consumer', 'd.apk': 'com.veloster.dashboard', 'r.apk': 'com.veloster.dashboard'}[name]
    if (state / ('foreign-' + package)).exists():
        send(b'Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]\r\n')
    elif (state / ('refuse-' + package)).exists():
        send(b'pkg: ' + args[-1].encode() + b' SECRETSERIAL\r\nFailure [' + (state / ('refuse-' + package)).read_bytes() + b']\r\n')
    else:
        shutil.copy(args[-1], state / (package + '.apk')); send(b'Success\r\n')
elif args[0] == 'uninstall':
    (state / ('foreign-' + args[1])).unlink(); (state / (args[1] + '.apk')).unlink(); send(b'Success\r\n')
elif args[0] == 'pull':
    source = args[1]
    if source.startswith('/data/app/') and (state / 'nopull').exists():
        sys.exit(1)
    source = state / (source.split('/')[3] + '.apk') if source.startswith('/data/app/') else state / source.lstrip('/')
    if source.is_file():
        shutil.copy(source, args[2])
    else:
        sys.exit(1)
elif args[0] == 'shell':
    command = args[1]
    marked = command.endswith('; echo __rc=$?')
    command = command.replace('; echo __rc=$?', '')
    code, out = 0, b''
    run = re.match(r'run-as (\S+) (\w+) ?(.*)', command)
    if command == 'echo ok':
        out = b'ok\n'
    elif command.startswith('getprop'):
        out = {'ro.build.version.release': b'4.2.2', 'ro.build.version.sdk': b'17',
               'ro.product.name': (state / 'product').read_bytes(), 'ro.build.product': b'JS.KOR.TEST', 'ro.build.version.incremental': b'eng.test'}[command.split()[1]] + b'\n'
    elif command.startswith('pm path'):
        package = command.split()[2]
        out = b'package:/data/app/' + package.encode() + b'/x.apk\n' if (state / (package + '.apk')).exists() else b''
    elif command.startswith('dumpsys package'):
        out = b'    versionCode=27 targetSdk=17\n' if (state / (command.split()[2] + '.apk')).exists() else b''
    elif command.startswith('dumpsys window'):
        out = (state / 'focus').read_bytes()
    elif command == 'ps':
        out = b'USER PID PPID VSIZE RSS WCHAN PC NAME\nu0_a1 70 1 9 9 ffff 0000 S org.jsapi.tester\nu0_a2 80 1 9 9 ffff 0000 S com.veloster.dashboard\nu0_a3 90 1 9 9 ffff 0000 S com.other.app\n'
    elif command.startswith('cat /proc/uptime /proc/stat'):
        # 부를 때마다 40초가 흐르고 Tester는 4초, 그중 읽기 스레드는 1초를 쓴다.
        count = state / 'cpu-count'
        n = int(count.read_text()) + 1 if count.exists() else 1
        count.write_text(str(n))
        line = lambda pid, name, ticks: '%%d (%%s) S 1 0 0 0 0 0 0 0 0 0 %%d 0 0 0 20 0 5 0 500 9 9\n' %% (pid, name, ticks)
        out = ('%%d.00 5.00\ncpu  %%d 0 0 %%d 0 0 0 0 0 0\ncpu0 1 0 0 1 0 0 0 0 0 0\nintr 5 5\n' %% (100 + 40 * n, 2000 * n, 6000 * n)
               + line(70, 'org.jsapi.tester', 400 * n) + line(80, 'veloster.dashboard', 800 * n)
               + line(70, 'org.jsapi.tester', 300 * n) + line(71, 'jsapi-hscan (r)', 100 * n)
               + line(80, 'veloster.dashboard', 800 * n)).encode()
        if (state / 'nocpu').exists():
            code, out = 1, b'/proc/stat: Permission denied\n'
    elif command.startswith('cat /proc/uptime'):
        out = b'123.45 100.00\n'
    elif command.startswith('screencap'):
        target = state / 'data/local/tmp/js-field.png'; target.parent.mkdir(parents=True, exist_ok=True); target.write_bytes(b'PNG')
    elif command.startswith('rm '):
        (state / command.split()[-1].lstrip('/')).unlink()
    elif run:
        base = state / 'data/data' / run.group(1)
        if run.group(2) == 'ls':
            folder = base / run.group(3).split()[-1]
            if folder.is_dir():
                out = ''.join('-rw------- u0_a1 u0_a1 %%8d 2026-12-25 10:00 %%s\n' %% (p.stat().st_size, p.name) for p in sorted(folder.iterdir()) if p.is_file()).encode()
            else:
                code, out = 1, b'No such file or directory\n'
        elif run.group(2) == 'cat':
            out = (base / run.group(3)).read_bytes()
            if (state / 'mangle').exists():
                out = out.replace(b'\n', b'??')
        elif run.group(2) == 'rm':
            (base / run.group(3)).unlink()
    if marked:
        out += b'__rc=%%d\n' %% code
    send(out.replace(b'\n', b'\r\n'))
''' % sys.executable


class FieldSessionTest(unittest.TestCase):
    def setUp(self):
        base = ROOT / 'build' / 'tmp'
        base.mkdir(parents=True, exist_ok=True)
        self.temporary = tempfile.TemporaryDirectory(prefix='field-session-', dir=base)
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.state, self.kit, self.out = (self.root / n for n in ('state', 'kit', 'out'))
        for folder in (self.state, self.kit):
            folder.mkdir()
        self.adb = self.root / 'adb'
        self.adb.write_text(FAKE)
        self.adb.chmod(self.adb.stat().st_mode | stat.S_IXUSR)
        (self.state / 'product').write_text('js_kr')
        (self.state / 'focus').write_text('  mCurrentFocus=Window{1 u0 org.jsapi.tester/org.jsapi.tester.MainActivity}\n')
        apks = []
        for role, name in (('tester', 't.apk'), ('consumer', 'c.apk'), ('dashboard', 'd.apk'), ('rollback', 'r.apk')):
            (self.kit / name).write_bytes(role.encode())
            apks.append({'role': role, 'file': name, 'versionCode': 27, 'sha256': hashlib.sha256(role.encode()).hexdigest()})
        (self.kit / 'manifest.json').write_text(json.dumps({'apks': apks}))
        field = self.device('org.jsapi.tester', 'files/field')
        self.write_field(field / 'field-5.jsonl')
        # 줄 끝 바꾸기에 걸리는 바이트가 확실히 들어가게 한다.
        self.trace = gzip.compress(bytes(range(256)) * 40 + b'\r\n\n\r', compresslevel=0)
        assert b'\r\n' in self.trace and b'\n' in self.trace
        (self.device('org.jsapi.tester', 'files/traces') / 'trace-1.jsonl.gz').write_bytes(self.trace)
        (self.device('org.jsapi.tester', 'files/traces') / 'trace-2.jsonl.partial').write_bytes(b'{}\n')
        (self.device('com.veloster.dashboard', 'files/diagnostics') / 'js-session.log').write_text(
            'JS_SESSION v=1 S t=1000 path=js-api transmission=1 slots=0:V:800.0:10:hscan,1:N\n')

    def device(self, package, folder):
        path = self.state / 'data/data' / package / folder
        path.mkdir(parents=True, exist_ok=True)
        return path

    @staticmethod
    def write_field(path):
        path.write_text(json.dumps({'rec': 'state', 't': 1, 'signals': {
            'vehicle.speed': {'s': 'AVAILABLE', 'v': 12.5}, 'transmission.gear': {'s': 'PERMISSION_DENIED', 'e': 'PERMISSION_DENIED'}}}) + '\n')

    def play(self, *args, answers='\n' * 200):
        environment = dict(os.environ, FAKE_STATE=str(self.state), PYTHONDONTWRITEBYTECODE='1')
        return subprocess.run([sys.executable, str(SCRIPT), *args, '--adb', str(self.adb), '--kit', str(self.kit),
                               '--out', str(self.out), '--pace', '0'], input=answers, text=True, env=environment,
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=100)

    def session(self):
        return sorted(p for p in self.out.iterdir() if p.is_dir())[-1]

    def records(self):
        return [json.loads(line) for line in (self.session() / 'session.jsonl').read_text().splitlines()]

    def calls(self):
        return (self.state / 'calls.txt').read_text()

    def test_whole_session(self):
        (self.state / 'org.jsapi.tester.consumer.apk').write_bytes(b'old')
        (self.state / 'foreign-org.jsapi.tester.consumer').touch()
        done = self.play('run', answers='y\n' + '\n' * 200)
        self.assertEqual(0, done.returncode, done.stdout)
        records, calls = self.records(), self.calls()
        self.assertEqual([True] * 3, [r['match'] for r in records if r['kind'] == 'readback'])
        self.assertIn('micom(PERMISSION_DENIED)', done.stdout)
        self.assertIn('--es step GEAR_R', calls)
        # 원본은 바이트까지 같고, 확인한 뒤에만 차에서 지운다. 쓰는 중인 파일은 건드리지 않는다.
        saved = list(self.session().rglob('trace-1.jsonl.gz'))
        self.assertEqual([self.trace], [p.read_bytes() for p in saved])
        traces = self.device('org.jsapi.tester', 'files/traces')
        self.assertEqual(['trace-2.jsonl.partial'], [p.name for p in traces.iterdir()])
        self.assertTrue((self.session() / 'device/99-final/org.jsapi.tester/trace-2.jsonl.partial').is_file())
        self.assertTrue((self.device('org.jsapi.tester', 'files/field') / 'field-5.jsonl').is_file())
        with zipfile.ZipFile(self.session().with_suffix('.zip')) as bundle:
            names = [n.split('/', 1)[1] for n in bundle.namelist()]
            text = b''.join(bundle.read(n) for n in bundle.namelist())
        for name in ('session.jsonl', 'logcat.txt', 'summary.txt', 'SHA256SUMS'):
            self.assertIn(name, names)
        self.assertNotIn(b'SECRETSERIAL', text)
        self.assertFalse([n for n in names if n.endswith('.apk')])
        summary = (self.session() / 'summary.txt').read_text()
        self.assertIn('vehicle.speed: 12.5 ~ 12.5', summary)
        self.assertIn('transmission.gear: PERMISSION_DENIED', summary)
        self.assertIn('Dashboard js-api 경로: 1초 기록, 값이 나온 칸 1/36', summary)
        cpu = [r for r in records if r['kind'] == 'cpu']
        self.assertTrue(cpu and all(r['ok'] and r['system'] == 25.0 for r in cpu))
        self.assertEqual({'org.jsapi.tester': {'percent': 10.0, 'threads': {'org.jsapi.tester': 7.5, 'jsapi-hscan (r)': 2.5}},
                          'com.veloster.dashboard': {'percent': 20.0, 'threads': {'veloster.dashboard': 20.0}}}, cpu[0]['apps'])
        self.assertIn('DRIVE_JSAPI (40초) com.veloster.dashboard: 20%, 차 전체 25.0%', summary)
        self.assertNotIn(b'com.other.app', text)
        # 차량이나 시스템을 바꾸는 명령은 없다.
        for word in ('exec-out', 'setprop', 'settings put', 'logcat -c', 'reboot', 'pm clear', 'su ', 'uninstall com.veloster', 'input '):
            self.assertNotIn(word, calls)

    def test_wrong_car_installs_nothing(self):
        (self.state / 'product').write_text('other')
        done = self.play('run')
        self.assertIn('준비한 차와 다릅니다', done.stdout)
        self.assertNotIn('install ', self.calls())

    def test_stop_and_resume_keep_one_folder(self):
        first = self.play('run', '--short', answers='\n\nq\n')
        self.assertIn('--from', first.stdout)
        folder = self.session()
        (self.state / 'drop').write_text('2')
        second = self.play('run', '--short', '--from', 'RESTART')
        self.assertEqual(0, second.returncode, second.stdout)
        self.assertEqual(folder, self.session())
        steps = [r['step'] for r in self.records() if r['kind'] == 'step']
        self.assertIn('RESTART_JSAPI', steps)
        self.assertNotIn('DRIVE_LEGACY', steps)

    def test_unreadable_cpu_does_not_stop_the_session(self):
        (self.state / 'nocpu').touch()
        done = self.play('run', '--short')
        self.assertEqual(0, done.returncode, done.stdout)
        self.assertIn('모든 단계가 끝났습니다', done.stdout)
        self.assertEqual({False}, {r['ok'] for r in self.records() if r['kind'] == 'cpu'})
        self.assertIn('CPU 측정: 30초 넘는 단계의 값이 아직 없습니다', done.stdout)

    def test_restarted_app_has_no_cpu_figure(self):
        sys.path.insert(0, str(SCRIPT.parent))
        self.addCleanup(sys.path.remove, str(SCRIPT.parent))
        from field_session import cpu_use
        app = lambda pid: {'a': {'pid': pid, 'start': '5', 'ticks': 9, 'threads': {}}}
        self.assertEqual({'a': {'restarted': True}}, cpu_use({'up': 1.0, 'apps': app('7')}, {'up': 50.0, 'apps': app('8')})['apps'])
        # 차가 다시 켜지면 시각이 뒤로 간다.
        self.assertEqual({'ok': False}, cpu_use({'up': 50.0, 'apps': {}}, {'up': 9.0, 'apps': {}}))

    def test_broken_copy_is_never_deleted(self):
        (self.state / 'mangle').touch()
        done = self.play('collect')
        self.assertEqual(0, done.returncode, done.stdout)
        # cat이 깨져도 pull로 받아 같은 내용인지 확인한다.
        self.assertEqual([self.trace], [p.read_bytes() for p in self.session().rglob('trace-1.jsonl.gz')])
        broken = self.device('org.jsapi.tester', 'files/traces') / 'trace-3.jsonl.gz'
        broken.write_bytes(self.trace[:-9])
        done = self.play('collect')
        self.assertIn('차에 그대로 있음', done.stdout)
        self.assertTrue(broken.is_file())

    def test_install_failures_leave_evidence(self):
        for package, code in (('org.jsapi.tester', 'INSTALL_FAILED_INSUFFICIENT_STORAGE'),
                              ('com.veloster.dashboard', 'INSTALL_FAILED_VERSION_DOWNGRADE')):
            (self.state / ('refuse-' + package)).write_text(code)
        (self.state / 'unauthorized').touch()
        done = self.play('run')
        self.assertIn('USB 디버깅 허용', done.stdout)
        self.assertIn('두 앱 모두 설치하지 못했습니다', done.stdout)
        self.assertNotIn('--from', done.stdout)
        results = {r['role']: r for r in self.records() if r['kind'] == 'install'}
        self.assertEqual('INSTALL_FAILED_INSUFFICIENT_STORAGE', results['tester']['result'])
        self.assertIn('INSTALL_FAILED_VERSION_DOWNGRADE', results['dashboard']['detail'])
        self.assertNotIn('SECRETSERIAL', json.dumps(results))
        self.assertTrue(self.session().with_suffix('.zip').is_file())

    def test_dashboard_is_not_replaced_without_a_copy(self):
        (self.state / 'com.veloster.dashboard.apk').write_bytes(b'v27')
        (self.state / 'nopull').touch()
        done = self.play('run', answers='\nq\n')
        self.assertIn('복사하지 못했습니다', done.stdout)
        self.assertEqual(b'v27', (self.state / 'com.veloster.dashboard.apk').read_bytes())

    def test_lost_connection_is_not_reported_as_collected(self):
        (self.state / 'drop').write_text('100000')
        # 연결 확인 뒤 끊긴 경우를 바로 수집 단계로 본다.
        program = ('import sys, argparse; sys.path.insert(0, %r); import field_session as f; from pathlib import Path\n'
                   's = f.Session(argparse.Namespace(adb=%r, out=%r, mode="run", pace=0), {})\n'
                   's.adb.serial = "SECRETSERIAL"; assert not s.collect("x"); s.close()'
                   % (str(SCRIPT.parent), str(self.adb), str(self.out)))
        done = subprocess.run([sys.executable, '-c', program], text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                              env=dict(os.environ, FAKE_STATE=str(self.state), PYTHONDONTWRITEBYTECODE='1'), timeout=60)
        self.assertEqual(0, done.returncode, done.stdout)
        self.assertIn('떠나기 전에', done.stdout)

    def cut_while_waiting(self, number, *args):
        """주행 단계의 답을 기다리는 동안 신호를 보낸다."""
        environment = dict(os.environ, FAKE_STATE=str(self.state), PYTHONDONTWRITEBYTECODE='1')
        process = subprocess.Popen([sys.executable, str(SCRIPT), 'run', *args, '--adb', str(self.adb), '--kit', str(self.kit),
                                    '--out', str(self.out), '--pace', '0'], stdin=subprocess.PIPE, text=True, env=environment,
                                   stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        self.addCleanup(process.stdout.close)
        self.addCleanup(process.kill)
        process.stdin.write('\n')
        process.stdin.flush()
        for line in process.stdout:
            if line.startswith('  Enter='):
                break
        time.sleep(0.3)
        before = self.calls().count('org.jsapi.tester/.MainActivity')
        process.send_signal(number)
        output = process.stdout.read()
        process.stdin.close()
        self.assertEqual(-number if number == signal.SIGKILL else 1, process.wait(30), output)
        # 차 화면을 바꾸면 주행 기록이 끝나므로 그대로 둔다.
        self.assertEqual(before, self.calls().count('org.jsapi.tester/.MainActivity'))
        return output

    def test_signal_leaves_a_reason_and_resume_continues_the_same_step(self):
        output = self.cut_while_waiting(signal.SIGTERM, '--short', '--from', 'DRIVE')
        self.assertIn('--resume', output)
        folder, records = self.session(), self.records()
        self.assertEqual('SIGTERM', [r for r in records if r['kind'] == 'signal'][0]['name'])
        self.assertIn('SIGTERM', records[-1]['reason'])
        done = self.play('run', '--resume')
        self.assertEqual(0, done.returncode, done.stdout)
        self.assertEqual([folder], [p for p in self.out.iterdir() if p.is_dir()])
        steps = [r['step'] for r in self.records() if r['kind'] == 'step']
        self.assertEqual(['DRIVE_RECORD', 'DRIVE_RECORD', 'DRIVE_JSAPI', 'RESTART_JSAPI', 'BACK_TO_LEGACY'], steps)
        self.assertEqual('done', self.records()[-1]['reason'])

    def test_killed_run_is_noticed_by_the_next_one(self):
        self.cut_while_waiting(signal.SIGKILL, '--from', 'DRIVE')
        self.assertEqual('step', self.records()[-1]['kind'])
        # 이어서 한 단계를 답한 뒤 입력이 끝나도 이유가 남고, 다음에는 그다음 단계부터 한다.
        done = self.play('run', '--resume', answers='\n')
        self.assertEqual(1, done.returncode, done.stdout)
        self.assertIn('이유를 남기지 못하고', done.stdout)
        ends = [r for r in self.records() if r['kind'] == 'run_end']
        self.assertEqual(['lost', '입력이 끝났습니다'], [r['reason'] for r in ends])
        self.assertTrue(ends[0]['last_log'])
        done = self.play('run', '--resume')
        self.assertEqual(0, done.returncode, done.stdout)
        self.assertEqual(['DRIVE_RECORD'] * 2 + ['DRIVE_JSAPI'] * 2 + ['DRIVE_LEGACY', 'RESTART_JSAPI', 'BACK_TO_LEGACY'],
                         [r['step'] for r in self.records() if r['kind'] == 'step'])

    def test_unexpected_error_leaves_its_place(self):
        (self.kit / 'broken.py').write_text(
            'import sys; sys.path.insert(0, %r); import field_session as f\n'
            'def fail(self): raise ValueError("SECRETSERIAL")\n'
            'f.Session.uptime = fail; f.main()\n' % str(SCRIPT.parent))
        done = subprocess.run([sys.executable, str(self.kit / 'broken.py'), 'run', '--from', 'RESTART', '--adb', str(self.adb),
                               '--kit', str(self.kit), '--out', str(self.out), '--pace', '0'], input='\n' * 9, text=True,
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=60,
                              env=dict(os.environ, FAKE_STATE=str(self.state), PYTHONDONTWRITEBYTECODE='1'))
        self.assertEqual(1, done.returncode, done.stdout)
        self.assertIn('ValueError (broken.py:2)', self.records()[-1]['reason'])
        self.assertNotIn('SECRETSERIAL', done.stdout + (self.session() / 'session.jsonl').read_text())

    def test_newer_dashboard_in_the_car_is_kept_and_used(self):
        manifest = json.loads((self.kit / 'manifest.json').read_text())
        for entry in manifest['apks']:
            entry['versionCode'] = 26 if entry['role'] in ('dashboard', 'rollback') else 27
        (self.kit / 'manifest.json').write_text(json.dumps(manifest))
        (self.state / 'com.veloster.dashboard.apk').write_bytes(b'v27')
        done = self.play('run', '--short')
        self.assertEqual(0, done.returncode, done.stdout)
        self.assertIn('차 v27, 준비한 파일 v26', done.stdout)
        self.assertNotIn('설치하지 못한 앱', done.stdout)
        self.assertFalse([line for line in self.calls().splitlines() if line.startswith('install') and 'd.apk' in line])
        self.assertIn('DASH_JSAPI', [r['step'] for r in self.records() if r['kind'] == 'step'])
        self.assertEqual(1, self.play('rollback').returncode)
        self.assertEqual(b'v27', (self.state / 'com.veloster.dashboard.apk').read_bytes())

    def test_rollback_and_check(self):
        self.assertEqual(0, self.play('check').returncode)
        done = self.play('rollback')
        self.assertEqual(0, done.returncode, done.stdout)
        self.assertEqual(b'rollback', (self.state / 'com.veloster.dashboard.apk').read_bytes())
        (self.kit / 't.apk').write_bytes(b'changed')
        self.assertNotEqual(0, self.play('check').returncode)


if __name__ == '__main__':
    unittest.main()
