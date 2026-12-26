#!/usr/bin/env python3
"""한 번의 실차 확인을 안내하고 증거를 모은다. 표준 라이브러리만 쓴다.

  python3 field_session.py check       집에서: 파일과 adb 확인 (차 없이)
  python3 field_session.py run         차에서: 처음부터 끝까지 안내
  python3 field_session.py run --short 차에서: 핵심만
  python3 field_session.py run --resume       끊긴 단계부터 같은 폴더에 이어서
  python3 field_session.py run --from DRIVE   고른 묶음부터 같은 폴더에 이어서
  python3 field_session.py collect     지금까지 쌓인 기록만 가져와 묶기
  python3 field_session.py rollback    되돌리기용 Dashboard 설치

차량 설정·시스템 파일은 바꾸지 않고, 로그 버퍼도 지우지 않는다. 앱 제거는 물어본 뒤 시험 앱만 한다.
"""
import argparse
import datetime
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import signal
import subprocess
import sys
import threading
import time
import zipfile
import zlib

HERE = Path(__file__).resolve().parent
TESTER, CONSUMER, DASHBOARD = 'org.jsapi.tester', 'org.jsapi.tester.consumer', 'com.veloster.dashboard'
PACKAGES = {'tester': TESTER, 'consumer': CONSUMER, 'dashboard': DASHBOARD, 'rollback': DASHBOARD}
# 실제 차의 ro.build.product에는 빌드마다 바뀌는 이름이 들어 있어 비교하지 않고 기록만 한다.
EXPECTED = {'ro.build.version.release': '4.2.2', 'ro.build.version.sdk': '17', 'ro.product.name': 'js_kr'}
PROPS = ('ro.build.version.release', 'ro.build.version.sdk', 'ro.build.product', 'ro.product.name',
         'ro.build.version.incremental')
# 필요한 태그만 받는다. 전체 로그에는 다른 앱의 개인정보가 섞일 수 있다.
LOG_TAGS = ('JSAPI_FIELD:V', 'JSAPI_VEHICLE_TEST:V', 'JSLogger:V', 'JSSession:V', 'VehicleDash:V', 'NDashboard:V',
            'AndroidRuntime:E', 'DEBUG:V', 'dalvikvm:W', 'PackageManager:W', 'ActivityManager:W')
TOP = '-f 0x34000000'  # 같은 앱 화면이 겹겹이 쌓이지 않게 한다.
# 앱 안 폴더, 가져올 파일 이름, 확인 뒤 차에서 지울지
REMOTE = {TESTER: (('files/field', r'field-\d+\.jsonl', False), ('files/traces', r'[\w.-]+\.jsonl\.(gz|partial)', True),
                   ('files', r'vehicle-api-(diagnostic|first-test)-[0-9a-f-]+\.json', False)),
          DASHBOARD: (('files/diagnostics', r'[\w.-]+\.log', False),)}

FIELD, SCAN, SAVE, DASH, MANUAL = 'field', 'scan', 'save', 'dash', None
# (단계 이름, 띄울 화면, 자동으로 기다릴 초, 할 일). short=True 만 짧은 순서에 들어간다.
STAGES = (
    ('IGNITION', '점화만 켬 (엔진은 끔, P)', True, (
        ('IGN_ENGINE_OFF', FIELD, 30, '점화만 켜고 엔진은 끈 채로 둡니다. 아무것도 누르지 않습니다.', True),
        ('SCAN_START', SCAN, 40, '접근 경로 전체 점검이 저절로 시작됩니다. 끝날 때까지 기다립니다.', True),
        ('SCAN_BODY', MANUAL, 5, '운전석 문, 조수석 문, 트렁크를 하나씩 열고 닫고, 공조를 켜서 온도를 한 칸 올렸다 내립니다. 화면은 그대로 둡니다.', True),
        ('SCAN_SAVE', SAVE, 5, '결과를 저장합니다. 누를 것은 없습니다.', True),
        ('CONSUMER', 'consumer', 3, '"테스터 API 서비스에 연결하고 상태 조회"를 누르고 결과가 나올 때까지 기다립니다.', False))),
    ('IDLE', '시동 켬, 정차 (P, 주차 브레이크)', True, (
        ('IDLE_BASE', FIELD, 40, '시동을 걸고 P에서 가만히 둡니다. 계기판의 누적거리·주행가능거리·평균연비·외기온을 적어 주세요.', True),
        ('BRAKE', FIELD, 3, '브레이크를 세 번, 매번 2초씩 밟았다 뗍니다.', True),
        ('GEAR_R', FIELD, 5, '브레이크를 밟은 채 R에 넣고 5초 기다립니다. 후방 화면이 나왔는지 적어 주세요.', True),
        ('GEAR_N', FIELD, 5, '브레이크를 밟은 채 N에 넣고 5초 기다립니다.', True),
        ('GEAR_D', FIELD, 5, '브레이크를 밟은 채 D에 넣고 5초 기다립니다.', True),
        ('GEAR_M', FIELD, 5, '브레이크를 밟은 채 수동(M)으로 옮겨 5초 기다립니다. 계기판에 뜬 단수를 적어 주세요.', True),
        ('GEAR_P', FIELD, 5, 'P로 되돌립니다.', True),
        ('ACCEL_P', FIELD, 3, 'P에서 가속 페달을 살짝 밟아 2,000 rpm까지 올렸다 뗍니다. 두 번 합니다.', True),
        ('STEER_LEFT', FIELD, 3, '핸들을 왼쪽으로 반 바퀴 돌려 3초 두고 가운데로 되돌립니다.', True),
        ('STEER_RIGHT', FIELD, 3, '핸들을 오른쪽으로 반 바퀴 돌려 3초 두고 가운데로 되돌립니다.', True),
        ('SIGNAL_LEFT', FIELD, 6, '왼쪽 방향지시등을 켜고 다섯 번 깜빡인 뒤 끕니다.', True),
        ('SIGNAL_RIGHT', FIELD, 6, '오른쪽 방향지시등을 켜고 다섯 번 깜빡인 뒤 끕니다.', True),
        ('HAZARD', FIELD, 6, '비상등을 켜고 다섯 번 깜빡인 뒤 끕니다.', True),
        ('LIGHTS', FIELD, 3, '전조등 스위치를 끔 → 미등 → 하향등 → 오토 순서로 각 4초씩 둡니다. 마지막에 상향등을 2초 켰다 끕니다.', False),
        ('MODE_NORMAL', FIELD, 4, '주행 모드를 노멀로 둡니다.', True),
        ('MODE_SPORT', FIELD, 4, '주행 모드를 스포츠로 바꿉니다.', True),
        ('MODE_ECO', FIELD, 4, '주행 모드를 에코로 바꿉니다. 없으면 s를 입력합니다.', False),
        ('MODE_SMART', FIELD, 4, '주행 모드를 스마트로 바꿉니다. 없으면 s를 입력합니다.', False),
        ('MODE_BACK', FIELD, 4, '주행 모드를 평소 쓰던 것으로 되돌립니다.', True),
        ('FIRST_TEST', 'main', 0, '"첫 실차 시험 · 누적거리 및 Bluetooth 오디오"를 누르고 화면 안내대로 계기판 누적거리를 비교한 뒤 저장합니다. Bluetooth 음악은 휴대폰이 연결돼 있을 때만 합니다.', False))),
    ('DASH', 'Dashboard 두 경로 비교, 정차', True, (
        ('DASH_LEGACY', DASH, 60, '설정 → 차량 설정에서 변속기를 DCT로 맞춥니다. 설정 → 진단 → Bindings에서 "차량 데이터"가 "기존"인지 봅니다. 메인 화면으로 돌아와 P에서 1분 둡니다.', True),
        ('DASH_JSAPI', DASH, 60, '설정 → 진단 → Bindings에서 "차량 데이터"를 눌러 "js-api (시험)"으로 바꿉니다. 버튼에 나온 글자를 적고 메인 화면으로 돌아와 P에서 1분 둡니다.', True),
        ('DASH_GEARS', DASH, 3, '브레이크를 밟은 채 R → N → D → P로 옮기며 각 5초 둡니다. 화면 기어 표시가 다르면 적어 주세요.', True),
        ('DASH_SWITCH', DASH, 3, 'Bindings에서 "차량 데이터"를 여섯 번 눌러 경로를 오갑니다. 매번 "전환 중"이 사라진 뒤 누릅니다. 마지막은 "js-api (시험)"이어야 합니다.', False),
        ('DASH_REENTER', DASH, 3, '홈으로 나갔다가 Dashboard로 돌아오기를 다섯 번 합니다. 값이 다시 나오는지 봅니다.', True))),
    ('DRIVE', '주행 (운전 중에는 화면도 컴퓨터도 만지지 않음)', True, (
        ('DRIVE_RECORD', FIELD, 5, '이 화면을 켜 둔 채 평소처럼 10분쯤 달립니다. 가능하면 60~80 km/h 일정 속도 구간을 넣습니다. 안전한 곳에 세우고 P에 둔 다음에만 Enter를 누릅니다.', True),
        ('DRIVE_JSAPI', DASH, 5, '출발 전에 "차량 데이터"가 js-api인지 봅니다. 5분쯤 달리고, 세우고 P에 둔 다음에만 Enter를 누릅니다.', True),
        ('DRIVE_LEGACY', DASH, 5, '정차한 채 Bindings에서 "기존"으로 바꾼 뒤 같은 방식으로 5분쯤 달립니다. 세우고 P에 둔 다음에만 Enter를 누릅니다.', False))),
    ('RESTART', '시동 껐다 켜기, 정차', True, (
        ('RESTART_JSAPI', DASH, 3, 'Bindings에서 "js-api (시험)"으로 바꾸고, 시동을 껐다가 1분 뒤 다시 켭니다. 화면이 꺼져 연결이 끊겨도 괜찮습니다. Dashboard를 다시 열어 값이 나오는지 보고 적습니다.', True),
        ('BACK_TO_LEGACY', DASH, 5, 'Bindings에서 "차량 데이터"를 "기존"으로 되돌리고 값이 나오는지 봅니다.', True))),
)


class Stop(Exception):
    pass


class Cut(Stop):
    """사용자가 멈춘 것이 아니라 스크립트만 끝나는 경우. 차 안의 기록은 계속되므로 건드리지 않는다."""


def say(text=''):
    try:
        print(text, flush=True)
    except OSError:
        pass  # 터미널이 사라져도 기록은 마저 쓴다.


def digest(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


class Adb:
    def __init__(self, program, serial=None):
        self.program, self.serial = program, serial

    def base(self):
        return [self.program] + (['-s', self.serial] if self.serial else [])

    def run(self, *args, timeout=60):
        """(성공 여부, 출력). 시간 초과와 끊김도 실패로 돌려준다."""
        try:
            done = subprocess.run(self.base() + list(args), stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                  stdin=subprocess.DEVNULL, timeout=timeout)
            return done.returncode == 0, done.stdout
        except subprocess.TimeoutExpired:
            return False, b'TIMEOUT'
        except OSError as failure:
            return False, type(failure).__name__.encode()

    def shell(self, command, timeout=30):
        """Android 4.2는 종료 코드를 돌려주지 않으므로 직접 붙여 읽는다."""
        ok, out = self.run('shell', command + '; echo __rc=$?', timeout=timeout)
        text = out.decode('utf-8', 'replace').replace('\r', '')
        match = re.search(r'__rc=(\d+)\s*$', text)
        return bool(ok and match and match.group(1) == '0'), re.sub(r'__rc=\d+\s*$', '', text)

    def devices(self):
        ok, out = Adb(self.program).run('devices', timeout=20)
        rows = [line.split() for line in out.decode('utf-8', 'replace').splitlines()[1:] if line.strip()]
        return [(row[0], row[1]) for row in rows if len(row) >= 2] if ok else []

    def alive(self):
        return self.shell('echo ok', timeout=8)[1].strip() == 'ok'


class LogStream(threading.Thread):
    """작은 로그 버퍼가 덮이기 전에 계속 받는다. 끊기면 다시 붙는다."""

    def __init__(self, adb, path):
        super().__init__(daemon=True)
        self.adb, self.path, self.process, self.ended = adb, path, None, False
        self.field = None

    def run(self):
        while not self.ended:
            try:
                with open(self.path, 'ab') as out:
                    out.write(('--- 연결 %s\n' % datetime.datetime.now().isoformat(timespec='seconds')).encode())
                    self.process = subprocess.Popen(self.adb.base() + ['logcat', '-v', 'threadtime', '-s'] + list(LOG_TAGS),
                                                    stdout=subprocess.PIPE, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL)
                    for line in self.process.stdout:
                        out.write(line.replace(b'\r', b''))
                        out.flush()
                        if b'FIELD v=1' in line:
                            self.field = (time.monotonic(), line.decode('utf-8', 'replace').strip().split('FIELD v=1 ')[-1])
                    self.process.wait()
            except OSError:
                pass
            for _ in range(20):
                if self.ended:
                    return
                time.sleep(0.1)

    def stop(self):
        self.ended = True
        if self.process and self.process.poll() is None:
            self.process.terminate()
        self.join(5)


class Session:
    def __init__(self, args, kit):
        self.args, self.kit = args, kit
        self.adb = Adb(args.adb)
        root = Path(args.out).resolve()
        old = sorted(p for p in root.glob('session-*') if p.is_dir())
        if old and (args.mode == 'collect' or getattr(args, 'start', None) or getattr(args, 'resume', False)):
            self.dir = old[-1]
        else:
            # 되돌리기 폴더가 섞이면 이어 하기가 엉뚱한 폴더를 고른다.
            prefix = 'rollback-' if args.mode == 'rollback' else 'session-'
            self.dir = root / (prefix + datetime.datetime.now().strftime('%Y%m%d-%H%M%S'))
        self.dir.mkdir(parents=True, exist_ok=True)
        self.log, self.installing = None, False

    # 기록 ---------------------------------------------------------------
    def note(self, kind, **fields):
        line = dict(kind=kind, pc_time=datetime.datetime.now().isoformat(timespec='seconds'), **fields)
        with open(self.dir / 'session.jsonl', 'a', encoding='utf-8') as out:
            out.write(json.dumps(line, ensure_ascii=False) + '\n')

    def ask(self, text):
        say(text)
        try:
            answer = input('> ').strip()
        except EOFError:
            raise Cut('입력이 끝났습니다')
        if answer == 'q':
            raise Stop('사용자가 멈췄습니다')
        return answer

    # 연결 ---------------------------------------------------------------
    def connect(self):
        while True:
            rows = self.adb.devices()
            ready = [serial for serial, state in rows if state == 'device']
            if self.args.serial:
                ready = [serial for serial in ready if serial == self.args.serial]
            if len(ready) == 1:
                self.adb.serial = ready[0]
                return
            if len(ready) > 1:
                self.ask('기기가 여러 대입니다. 차가 아닌 기기를 뽑고 Enter를 누르세요.')
            elif rows and rows[0][1] == 'unauthorized':
                self.ask('차가 이 컴퓨터를 아직 허용하지 않았습니다. 차 화면의 "USB 디버깅 허용" 창에서 확인을 누르고 Enter를 누르세요. (q = 그만)')
            elif rows:
                self.ask('기기 상태가 %s 입니다. 케이블을 다시 꽂고 Enter를 누르세요. (q = 그만)' % rows[0][1])
            else:
                self.ask('차가 보이지 않습니다. 케이블과 차의 USB 디버깅을 확인하고 Enter를 누르세요. (q = 그만)')

    def ensure(self):
        while not self.adb.alive():
            say('연결이 끊겼습니다. 다시 찾습니다. (차 안의 기록은 계속됩니다)')
            self.connect()
            if not self.adb.alive():
                self.ask('아직 응답이 없습니다. 케이블을 다시 꽂고 Enter를 누르세요.')

    def identify(self):
        # 끊긴 연결의 오류 글자를 다른 차로 오해하지 않는다.
        while True:
            self.ensure()
            answers = {name: self.adb.shell('getprop ' + name) for name in PROPS}
            if all(ok for ok, _ in answers.values()):
                break
        found = {name: text.strip() for name, (_, text) in answers.items()}
        wrong = {name: found[name] for name, value in EXPECTED.items() if found[name] != value}
        self.note('device', props=found, mismatch=sorted(wrong))
        if wrong:
            raise Stop('준비한 차와 다릅니다: %s. 설치하지 않고 멈춥니다.' % wrong)
        say('차 확인: Android %s, %s, %s' % (found['ro.build.version.release'], found['ro.product.name'],
                                         found['ro.build.version.incremental']))
        ok, space = self.adb.shell('df /data')
        self.note('storage', ok=ok, df=space.strip())
        say('저장 공간: ' + space.strip().splitlines()[-1] if space.strip() else '저장 공간을 읽지 못했습니다')

    # 설치 ---------------------------------------------------------------
    def installed(self, package):
        # 끊긴 연결을 "설치 안 됨"으로 오해하면 기존 앱을 복사해 두지 못한다.
        for _ in range(5):
            self.ensure()
            ok, text = self.adb.shell('dumpsys package ' + package)
            if ok:
                break
        else:
            raise Stop('설치된 앱을 확인하지 못했습니다')
        match = re.search(r'versionCode=(\d+)', text)
        return int(match.group(1)) if match else None

    def readback(self, package, stem):
        ok, text = self.adb.shell('pm path ' + package)
        match = re.search(r'package:(\S+)', text)
        if not match:
            return None
        target = self.dir / 'installed' / (stem + '.apk')
        target.parent.mkdir(exist_ok=True)
        ok, _ = self.adb.run('pull', match.group(1), str(target), timeout=180)
        return digest(target) if ok and target.is_file() else None

    def install(self, role):
        entry, package = self.kit[role], PACKAGES[role]
        before = self.installed(package)
        have = None
        for _ in range(3 if before is not None else 0):
            self.ensure()
            have = self.readback(package, package + '-before')
            if have:
                break
        self.note('before', role=role, version=before, sha256=have)
        if (before or 0) > entry.get('versionCode', before or 0):
            say('%s: 차에 더 높은 버전이 있습니다(차 v%d, 준비한 파일 v%d). 낮은 버전은 차가 거절하므로 설치하지 않습니다.'
                % (entry['file'], before, entry['versionCode']))
            self.note('install', role=role, result='KEPT_NEWER', version=before, offered=entry['versionCode'])
            if role == 'rollback':
                return False
            say('이 앱의 단계는 차에 있는 v%d로 진행합니다.' % before)
            return True
        if before is not None and have is None and package == DASHBOARD:
            if self.ask('기존 Dashboard를 컴퓨터에 복사하지 못했습니다. 설치하면 지금 버전으로 똑같이 되돌릴 수 없습니다. '
                        '그래도 설치할까요? (y / Enter=설치하지 않음)').lower() != 'y':
                self.note('install', role=role, result='SKIPPED_NO_BACKUP')
                return False
        if have == entry['sha256']:
            say('%s: 이미 같은 파일이 설치돼 있습니다.' % entry['file'])
            return True
        for attempt in range(3):
            _, out = self.adb.run('install', '-r', str(entry['path']), timeout=300)
            text = out.decode('utf-8', 'replace')
            code = re.search(r'INSTALL_\w+', text)
            code = code.group(0) if code else ('Success' if 'Success' in text else 'NO_ANSWER')
            detail = text.replace(str(entry['path']), entry['file']).replace(self.adb.serial or '\0', '<serial>')
            self.note('install', role=role, result=code, detail='' if code == 'Success' else detail.strip()[-300:])
            if code == 'Success':
                match = self.readback(package, package) == entry['sha256']
                self.note('readback', role=role, match=match, version=self.installed(package))
                say('%s 설치 %s' % (entry['file'], '완료, 차에서 다시 읽은 파일도 같습니다.' if match else '됐지만 다시 읽은 파일이 다릅니다!'))
                return match
            if 'UPDATE_INCOMPATIBLE' in code and package != DASHBOARD:
                answer = self.ask('%s 이전 시험 앱의 서명이 달라 덮어쓸 수 없습니다. 이 시험 앱만 지우고 다시 설치할까요? '
                                  '앱 안의 예전 시험 기록은 사라집니다. (y / Enter=건너뜀)' % package)
                if answer.lower() != 'y':
                    return False
                self.note('uninstall', role=role, result=self.adb.run('uninstall', package)[1].decode('utf-8', 'replace').strip()[:60])
                continue
            if code != 'NO_ANSWER':
                break
            self.ensure()
        say('%s 설치 실패: %s. 기존 앱은 그대로입니다. 나머지를 계속합니다.' % (entry['file'], code))
        return False

    def prepare(self):
        say('\n== 준비: 예전 기록 가져오기와 설치 (P, 주차 상태) ==')
        self.installing = True
        self.collect('00-before-install')
        results = {role: self.install(role) for role in ('tester', 'consumer', 'dashboard')}
        self.note('prepared', **results)
        if not results['tester'] and not results['dashboard']:
            raise Stop('두 앱 모두 설치하지 못했습니다')
        if not all(results.values()):
            self.ask('설치하지 못한 앱의 단계는 s로 건너뛰세요. Enter를 누르면 계속합니다.')
        self.installing = False

    # 화면과 단계 ----------------------------------------------------------
    def show(self, screen, step):
        start = {
            FIELD: '%s/.FieldSessionActivity %s --es step %s' % (TESTER, TOP, step),
            SCAN: '%s/.MainActivity %s --es field scan' % (TESTER, TOP),
            SAVE: '%s/.MainActivity %s --es field save' % (TESTER, TOP),
            'main': '%s/.MainActivity %s' % (TESTER, TOP),
            'consumer': '%s/.ConsumerActivity %s' % (CONSUMER, TOP),
            DASH: '%s/.DashboardActivity' % DASHBOARD}.get(screen)
        if not start:
            return True
        ok, out = self.adb.shell('am start -n ' + start)
        # am은 실패해도 0을 돌려주는 경우가 있다.
        return ok and 'Error' not in out and 'Exception' not in out

    def uptime(self):
        match = re.match(r'\s*(\d+\.\d+)', self.adb.shell('cat /proc/uptime')[1])
        return int(float(match.group(1)) * 1000) if match else None

    def cpu(self):
        """우리 앱의 누적 CPU 시간(1/100초). 단계 앞뒤의 차이로 사용률을 구한다. 읽지 못해도 진행은 막지 않는다."""
        ours, sample = {}, {'apps': {}}
        for line in self.adb.shell('ps', timeout=10)[1].splitlines():
            part = line.split()
            if len(part) > 2 and part[1].isdigit() and part[-1].split(':')[0] in (TESTER, CONSUMER, DASHBOARD):
                ours[part[1]] = part[-1]
        files = ''.join(' /proc/%s/stat' % pid for pid in ours) + ''.join(' /proc/%s/task/*/stat' % pid for pid in ours)
        text = self.adb.shell('cat /proc/uptime /proc/stat' + files, timeout=10)[1] if ours else ''
        pid = None
        for line in text.splitlines():
            up = re.match(r'(\d+\.\d+) \d+\.\d+\s*$', line)
            if up:
                sample['up'] = float(up.group(1))
            elif line.startswith('cpu '):
                ticks = [int(n) for n in line.split()[1:9]]
                sample['total'], sample['idle'] = sum(ticks), sum(ticks[3:5])
            one = re.match(r'(\d+) \((.*)\) \S (.+)$', line)
            rest = one.group(3).split() if one else []
            if len(rest) < 19:
                continue
            entry = {'start': rest[18], 'ticks': int(rest[10]) + int(rest[11])}
            # 앱 전체 줄이 모두 나온 뒤 스레드 줄이 앱 순서대로 나온다. 첫 스레드 번호는 앱 번호와 같다.
            if one.group(1) in ours and ours[one.group(1)] not in sample['apps']:
                sample['apps'][ours[one.group(1)]] = dict(entry, pid=one.group(1), threads={})
                continue
            pid = one.group(1) if one.group(1) in ours else pid
            if pid:
                sample['apps'][ours[pid]]['threads'][one.group(1)] = dict(entry, name=one.group(2))
        return sample if 'up' in sample else None

    def picture(self, step):
        """우리 앱이 앞에 있을 때만 화면을 찍는다."""
        # 이 Android에는 grep이 없을 수 있어 컴퓨터에서 고른다.
        focus = ' '.join(line for line in self.adb.shell('dumpsys window windows')[1].splitlines() if 'mCurrentFocus' in line)
        if not any(package + '/' in focus for package in (TESTER, CONSUMER, DASHBOARD)):
            return
        remote = '/data/local/tmp/js-field.png'
        if self.adb.shell('screencap -p ' + remote)[0]:
            (self.dir / 'screens').mkdir(exist_ok=True)
            self.adb.run('pull', remote, str(self.dir / 'screens' / ('%s-%s.png' % (step, datetime.datetime.now().strftime('%H%M%S')))))
        self.adb.shell('rm ' + remote)

    def status(self):
        latest = self.log.field if self.log else None
        if not latest or time.monotonic() - latest[0] > 15:
            return None
        return dict(part.split('=', 1) for part in latest[1].split() if '=' in part)

    def explain(self, state):
        if state is None:
            say('  ! 현장 기록 화면의 신호가 없습니다. 화면이 떠 있는지 보세요.')
            return
        bad = ['%s(%s)' % (name, state.get(name)) for name in ('hscan', 'nmode', 'micom', 'ignition', 'pgs') if state.get(name) != 'OK']
        say('  기록 %s, 값이 있는 신호 %s, %s' % (state.get('trace'), state.get('available'),
                                         '연결 모두 정상' if not bad else '연결 안 됨: ' + ', '.join(bad)))
        if state.get('trace') not in ('RECORDING', 'STARTING', 'IGNITION_OFF'):
            say('  ! 원본 기록이 멈춰 있습니다. 파일을 가져와 자리를 비웁니다.')
            self.collect('trace-room')

    def step(self, stage, name, screen, seconds, text):
        self.ensure()
        say('\n[%s] %s' % (name, text))
        shown = self.show(screen, name)
        if not shown:
            say('  ! 화면을 자동으로 열지 못했습니다. 차 화면에서 직접 열어 주세요.')
        self.note('step', stage=stage, step=name, begin=self.uptime(), shown=shown)
        before = self.cpu()
        if seconds and stage != 'DRIVE':
            say('  %d초 뒤에 물어봅니다.' % seconds)
            time.sleep(seconds * self.args.pace)
        answer = self.ask('  Enter=됐음 / 이상하거나 적을 값이 있으면 글로 / s=건너뜀 / q=그만')
        if stage == 'DRIVE':
            self.ensure()
        self.note('answer', stage=stage, step=name, end=self.uptime(), answer=answer)
        self.note('cpu', step=name, **cpu_use(before, self.cpu()))
        state = self.status() if screen == FIELD else None
        if screen == FIELD:
            self.note('field', step=name, state=state)
            self.explain(state)
        self.picture(name)

    # 수집 ---------------------------------------------------------------
    def listing(self, package, folder):
        ok, text = self.adb.shell('run-as %s ls -l %s' % (package, folder))
        files = {}
        for line in text.splitlines():
            match = re.match(r'-\S+\s+\S+\s+\S+\s+(\d+)\s+\S+\s+\S+\s+(\S+)$', line.strip())
            if match:
                files[match.group(2)] = int(match.group(1))
        return ok, files, text.strip()[:200]

    @staticmethod
    def intact(name, data, size, growing):
        if len(data) < size or (len(data) != size and not growing):
            return False
        if name.endswith('.gz'):
            try:
                reader = zlib.decompressobj(31)
                reader.decompress(data)
                return reader.eof
            except zlib.error:
                return False
        return True

    def fetch(self, package, path, name, size, growing):
        """run-as cat으로 읽는다. 이 차에서는 exec-out이 막혀 있고 shell은 줄 끝을 바꾸므로 되돌린다."""
        ok, raw = self.adb.run('shell', 'run-as %s cat %s' % (package, path), timeout=300)
        for data in (raw.replace(b'\r\n', b'\n'), raw):
            if ok and self.intact(name, data, size, growing):
                return data
        # 줄 끝이 다르게 바뀌는 경우: 잠깐 읽기를 열어 pull하고 되돌린다.
        folder = path.rsplit('/', 1)[0]
        self.adb.shell('run-as %s chmod 711 %s' % (package, folder))
        self.adb.shell('run-as %s chmod 644 %s' % (package, path))
        target = self.dir / 'pull.tmp'
        try:
            ok, _ = self.adb.run('pull', '/data/data/%s/%s' % (package, path), str(target), timeout=300)
            data = target.read_bytes() if ok and target.is_file() else None
        finally:
            self.adb.shell('run-as %s chmod 600 %s' % (package, path))
            self.adb.shell('run-as %s chmod 700 %s' % (package, folder))
            if target.exists():
                target.unlink()
        return data if data is not None and self.intact(name, data, size, growing) else None

    def collect(self, label):
        """단계마다 앱 안의 기록을 가져온다. 원본 추적은 확인된 것만 차에서 지워 다섯 개 제한을 피한다."""
        target, got, failed = self.dir / 'device' / label, 0, []
        for package, places in REMOTE.items():
            for folder, pattern, remove in places:
                ok, files, text = self.listing(package, folder)
                if not ok and not files:
                    self.note('listing', package=package, folder=folder, answer=text)
                    # 폴더가 없는 것은 정상이다. 답이 없으면 기록이 남아 있는지 알 수 없다.
                    if not self.adb.alive():
                        failed.append(folder)
                for name, size in sorted(files.items()):
                    # 쓰는 중인 추적은 끝난 다음에 가져온다. 마지막까지 남은 것은 앱이 갑자기 꺼진 기록이라 복사만 한다.
                    partial = name.endswith('.partial')
                    if not re.fullmatch(pattern, name) or (partial and label != '99-final'):
                        continue
                    data = self.fetch(package, folder + '/' + name, name, size, not name.endswith(('.gz', '.json')))
                    if data is None:
                        failed.append(name)
                        self.note('pull', name=name, size=size, ok=False)
                        continue
                    place = target / package
                    place.mkdir(parents=True, exist_ok=True)
                    (place / name).write_bytes(data)
                    self.note('pull', name=name, size=len(data), ok=True, sha256=hashlib.sha256(data).hexdigest())
                    got += 1
                    if remove and not partial and digest(place / name) == hashlib.sha256(data).hexdigest():
                        self.adb.shell('run-as %s rm %s/%s' % (package, folder, name))
        for package in (TESTER, DASHBOARD):
            text = self.adb.shell('dumpsys meminfo ' + package)[1]
            if 'TOTAL' in text:
                target.mkdir(parents=True, exist_ok=True)
                (target / ('meminfo-%s.txt' % package)).write_text(text, encoding='utf-8')
        say('기록 %d개를 가져왔습니다%s' % (got, '. 실패(차에 그대로 있음): ' + ', '.join(failed) if failed else '.'))
        return not failed

    def finish_trace(self):
        """현장 기록 화면을 떠나야 원본 파일이 완성된다."""
        self.show('main', 'END')
        time.sleep(4 * self.args.pace)

    # 전체 ---------------------------------------------------------------
    def history(self):
        path, out = self.dir / 'session.jsonl', []
        for line in path.read_text(encoding='utf-8').splitlines() if path.is_file() else ():
            try:
                out.append(json.loads(line))
            except ValueError:
                pass  # 쓰다가 꺼진 줄
        return out

    def watch_signals(self):
        """종료 신호가 오면 이유부터 남긴다. 강제 종료(SIGKILL)와 전원 꺼짐은 잡을 수 없어 다음 실행이 알아낸다."""
        def cut(number, _):
            for one in watched:
                signal.signal(one, signal.SIG_IGN)
            name = signal.Signals(number).name
            self.note('signal', name=name)
            raise Cut('종료 신호 %s' % name)
        # nohup처럼 이미 무시하기로 한 신호는 그대로 둔다.
        watched = [one for one in (signal.SIGTERM, getattr(signal, 'SIGHUP', None))
                   if one and signal.getsignal(one) != signal.SIG_IGN]
        for one in watched:
            signal.signal(one, cut)

    def check_lost(self, past):
        runs = [one for one in past if one.get('kind') in ('run', 'run_end')]
        if runs and runs[-1]['kind'] == 'run':
            log = self.dir / 'logcat.txt'
            last = datetime.datetime.fromtimestamp(log.stat().st_mtime).isoformat(timespec='seconds') if log.is_file() else None
            self.note('run_end', reason='lost', last_note=past[-1].get('pc_time'), last_log=last)
            say('지난 실행은 이유를 남기지 못하고 꺼졌습니다. 마지막 로그 시각: %s' % (last or '없음'))

    def play(self):
        past = self.history()
        self.check_lost(past)
        if self.args.resume:
            self.args.short = self.args.short or [one.get('short') for one in past if one.get('kind') == 'run'][-1:] == [True]
        self.note('run', short=self.args.short, start=self.args.start, resume=self.args.resume)
        self.watch_signals()
        try:
            self.note('run_end', reason=self.guide(past))
        except Cut as reason:
            self.cut_off(str(reason))
        except (Stop, KeyboardInterrupt) as reason:
            self.note('run_end', reason=str(reason) or 'interrupt')
            raise
        except Exception as failure:
            # 메시지에는 기기 번호가 섞일 수 있어 종류와 위치만 남긴다.
            trace = failure.__traceback__
            while trace.tb_next:
                trace = trace.tb_next
            self.cut_off('%s (%s:%d)' % (type(failure).__name__, Path(trace.tb_frame.f_code.co_filename).name, trace.tb_lineno))

    def cut_off(self, reason):
        self.note('run_end', reason=reason)
        if self.log:
            self.log.stop()
        say('\n스크립트가 끝납니다: %s. 차 안의 기록은 그대로 두었습니다.' % reason)
        say('같은 폴더에 이어서 하려면: python3 field_session.py run --resume (그만하려면 collect)')
        raise SystemExit(1)

    def unfinished(self, past):
        """마지막으로 하던 묶음의 번호와 이미 답한 단계. 묶음을 아직 시작하지 않았으면 단계 자리에 None."""
        names = [stage[0] for stage in STAGES]
        # --from으로 다시 한 묶음에서 예전 답을 이번 답으로 세지 않는다.
        begin = max([i for i, one in enumerate(past) if one.get('kind') == 'run' and not one.get('resume')], default=0)
        marks = [one for one in past[begin:] if one.get('kind') in ('step', 'stage_skipped')]
        if not marks:
            start = past[begin].get('start') if past else None
            return names.index(start) if start else -1, None
        if marks[-1]['kind'] == 'stage_skipped':
            return names.index(marks[-1]['stage']) + 1, None
        return names.index(marks[-1]['stage']), {one['step'] for one in past[begin:] if one.get('kind') == 'answer'}

    def guide(self, past):
        self.connect()
        self.identify()
        self.log = LogStream(self.adb, self.dir / 'logcat.txt')
        self.log.start()
        names = [stage[0] for stage in STAGES]
        first, answered = names.index(self.args.start) if self.args.start else -1, None
        if self.args.resume:
            first, answered = self.unfinished(past)
            say('이어서 할 곳: %s' % ('준비와 설치' if first < 0 else names[first] if first < len(names) else '마무리'))
        try:
            if first < 0:
                self.prepare()
            for stage, title, core, steps in STAGES[max(first, 0):]:
                chosen = [s for s in steps if s[4] or not self.args.short]
                say('\n==== %s ====' % title)
                if answered is not None:
                    chosen, answered = [s for s in chosen if s[0] not in answered], None
                elif self.ask('차를 이 상태로 만들고 Enter를 누르세요. (s = 이 묶음 건너뜀)') == 's':
                    self.note('stage_skipped', stage=stage)
                    continue
                for name, screen, seconds, text, _ in chosen:
                    self.step(stage, name, screen, seconds, text)
                    if name == 'DRIVE_RECORD':
                        self.finish_trace()
                        self.collect(name)
                self.finish_stage(stage)
            say('\n모든 단계가 끝났습니다.')
            result = 'done'
        except Cut:
            raise
        except (Stop, KeyboardInterrupt) as reason:
            result = str(reason) or 'interrupt'
            say('\n멈춥니다: %s' % (reason or 'Ctrl-C'))
            if self.installing:
                say('설치가 끝나지 않았습니다. 다시 하려면: python3 field_session.py run (끝난 앱은 건너뜁니다)')
            else:
                say('이어서 하려면: python3 field_session.py run --resume (묶음을 고르려면 --from <%s>)' % '|'.join(names))
            self.note('stopped', reason=result)
        self.close()
        return result

    def finish_stage(self, stage):
        self.ensure()
        if stage in ('IGNITION', 'IDLE', 'DRIVE'):
            self.finish_trace()
        self.collect(stage)
        say(summary(self.dir))

    def close(self):
        done = False
        if self.adb.serial and self.adb.alive():
            try:
                self.finish_trace()
                done = self.collect('99-final')
            except (OSError, KeyboardInterrupt) as failure:
                self.note('final_collect', error=type(failure).__name__)
        if not done:
            self.note('final_collect', ok=False)
            say('! 차에 남은 기록이 있을 수 있습니다. 차에서 떠나기 전에 케이블을 다시 꽂고 '
                'python3 field_session.py collect 를 실행하세요.')
        if self.log:
            self.log.stop()
        self.bundle()

    def bundle(self):
        (self.dir / 'summary.txt').write_text(summary(self.dir), encoding='utf-8')
        files = sorted(p for p in self.dir.rglob('*') if p.is_file() and p.name != 'SHA256SUMS'
                       and not (p.suffix == '.apk'))
        (self.dir / 'SHA256SUMS').write_text(''.join('%s  %s\n' % (digest(p), p.relative_to(self.dir)) for p in files))
        archive = self.dir.with_suffix('.zip')
        with zipfile.ZipFile(str(archive) + '.tmp', 'w', zipfile.ZIP_DEFLATED) as out:
            for path in files + [self.dir / 'SHA256SUMS']:
                out.write(path, self.dir.name + '/' + str(path.relative_to(self.dir)))
        os.replace(str(archive) + '.tmp', archive)
        say('\n보낼 파일 하나: %s (%.1f MB)' % (archive, archive.stat().st_size / 1e6))


def cpu_use(before, after):
    """두 시점 사이의 평균 사용률. 앱과 스레드는 코어 하나를 다 쓰면 100, 차 전체는 켜진 코어 전부가 100이다."""
    if not before or not after or after['up'] - before['up'] < 1:
        return {'ok': False}
    seconds = after['up'] - before['up']
    out = {'ok': True, 'seconds': round(seconds, 1), 'apps': {}}
    if after.get('total', 0) > before.get('total', 0) > 0:
        idle = (after['idle'] - before['idle']) / (after['total'] - before['total'])
        out['system'] = round(min(100, max(0, 100 * (1 - idle))), 1)
    for name, new in after['apps'].items():
        old = before['apps'].get(name)
        if not old or (old['pid'], old['start']) != (new['pid'], new['start']):
            out['apps'][name] = {'restarted': True}
            continue
        threads = {}
        for tid, one in new['threads'].items():
            was = old['threads'].get(tid)
            used = one['ticks'] - (was['ticks'] if was and was['start'] == one['start'] else 0)
            if used > 0:
                threads[one['name']] = threads.get(one['name'], 0) + used
        out['apps'][name] = {'percent': round((new['ticks'] - old['ticks']) / seconds, 1), 'threads': {
            key: round(used / seconds, 2) for key, used in sorted(threads.items(), key=lambda item: -item[1])}}
    return out


def cpu_lines(folder):
    path, out = folder / 'session.jsonl', []
    for line in path.read_text(encoding='utf-8').splitlines() if path.is_file() else ():
        try:
            one = json.loads(line)
        except ValueError:
            continue
        # 짧은 단계는 화면을 여는 비용이 대부분이라 원본에만 남긴다.
        if one.get('kind') != 'cpu' or not one.get('ok') or one['seconds'] < 30:
            continue
        for name, app in one['apps'].items():
            if app.get('percent'):
                top = ', '.join('%s %g' % item for item in list(app['threads'].items())[:4])
                out.append('  %s (%d초) %s: %g%%, 차 전체 %s%% [%s]' % (
                    one['step'], one['seconds'], name, app['percent'], one.get('system', '?'), top))
    return ['CPU 평균 (앱은 코어 하나 = 100%, 30초 넘는 단계만):'] + out if out else ['CPU 측정: 30초 넘는 단계의 값이 아직 없습니다.']


def summary(folder):
    """차를 떠나기 전에 볼 짧은 결과. 자세한 분석은 원본으로 한다."""
    signals, paths = {}, {}
    for path in sorted({p.name: p for p in sorted(folder.rglob('field-*.jsonl'))}.values()):
        for line in path.read_text(encoding='utf-8', errors='replace').splitlines():
            try:
                readings = json.loads(line)['signals']
            except (ValueError, KeyError, TypeError):
                continue
            for name, one in readings.items():
                entry = signals.setdefault(name, {'ok': 0, 'other': {}, 'values': []})
                if one.get('s') == 'AVAILABLE':
                    entry['ok'] += 1
                    if one.get('v') not in entry['values'] and len(entry['values']) < 500:
                        entry['values'].append(one.get('v'))
                else:
                    reason = one.get('e') or one.get('s')
                    entry['other'][reason] = entry['other'].get(reason, 0) + 1
    seen = set()
    for path in sorted(folder.rglob('js-session*.log')):
        for line in path.read_text(encoding='utf-8', errors='replace').splitlines():
            match = re.match(r'JS_SESSION v=1 S t=(\d+) path=(\S+) .* slots=(\S+)$', line)
            if not match or line in seen:
                continue
            seen.add(line)
            slots = paths.setdefault(match.group(2), {'lines': 0, 'ok': {}})
            slots['lines'] += 1
            for slot in match.group(3).split(','):
                part = slot.split(':')
                if len(part) > 1 and part[1] == 'V':
                    slots['ok'][int(part[0])] = slots['ok'].get(int(part[0]), 0) + 1
    out = ['== 지금까지의 결과 ==']
    if signals:
        got = sorted(name for name, one in signals.items() if one['ok'])
        out.append('값을 한 번이라도 받은 신호 %d/%d' % (len(got), len(signals)))
        for name in got:
            values = signals[name]['values']
            numbers = [v for v in values if isinstance(v, (int, float)) and not isinstance(v, bool)]
            out.append('  %s: %s' % (name, '%g ~ %g' % (min(numbers), max(numbers)) if numbers else ', '.join(map(str, values[:8]))))
        out.append('받지 못한 신호:')
        for name, one in sorted(signals.items()):
            if not one['ok']:
                out.append('  %s: %s' % (name, max(one['other'], key=one['other'].get) if one['other'] else '기록 없음'))
    else:
        out.append('현장 기록 파일이 아직 없습니다.')
    for path, one in sorted(paths.items()):
        out.append('Dashboard %s 경로: %d초 기록, 값이 나온 칸 %d/36 (번호 %s)' % (
            path, one['lines'], len(one['ok']), ' '.join(map(str, sorted(one['ok'])))))
    out.extend(cpu_lines(folder))
    crashes = 0
    if (folder / 'logcat.txt').is_file():
        crashes = (folder / 'logcat.txt').read_text(encoding='utf-8', errors='replace').count('FATAL EXCEPTION')
    out.append('앱 강제 종료 기록: %d번' % crashes)
    return '\n'.join(out) + '\n'


def load_kit(folder):
    manifest = json.loads((folder / 'manifest.json').read_text(encoding='utf-8'))
    kit = {entry['role']: dict(entry, path=folder / entry['file']) for entry in manifest['apks']}
    for role in PACKAGES:
        entry = kit.get(role)
        if not entry or not entry['path'].is_file() or digest(entry['path']) != entry['sha256']:
            raise SystemExit('준비한 파일이 없거나 다릅니다: ' + role + '. 묶음을 다시 풀어 주세요.')
    return kit


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('mode', choices=('check', 'run', 'collect', 'rollback'))
    parser.add_argument('--short', action='store_true', help='핵심 단계만')
    parser.add_argument('--from', dest='start', choices=[stage[0] for stage in STAGES], help='이 묶음부터 이어서')
    parser.add_argument('--resume', action='store_true', help='끊긴 단계부터 같은 폴더에 이어서')
    parser.add_argument('--adb', default=os.environ.get('ADB') or shutil.which('adb')
                        or str(Path.home() / 'Library/Android/sdk/platform-tools/adb'))
    parser.add_argument('--serial', help='기기가 여러 대일 때만')
    parser.add_argument('--kit', type=Path, default=HERE, help='manifest.json이 있는 폴더')
    parser.add_argument('--out', default='field-results', help='결과를 둘 폴더')
    parser.add_argument('--pace', type=float, default=1.0, help=argparse.SUPPRESS)
    args = parser.parse_args()
    kit = load_kit(args.kit.resolve())
    if args.mode == 'check':
        ok, out = Adb(args.adb).run('version', timeout=20)
        if not ok:
            raise SystemExit('adb를 실행할 수 없습니다. Android platform-tools를 설치하거나 --adb 경로를 주세요.')
        free = shutil.disk_usage('.').free / 1e9
        say('APK 4개 확인, %s, 남은 공간 %.0f GB' % (out.decode('utf-8', 'replace').splitlines()[0], free))
        say('집에서 할 준비가 끝났습니다.' if free > 2 else '컴퓨터 저장 공간을 2 GB 이상 비워 주세요.')
        return
    session = Session(args, kit)
    try:
        work(session, args)
    except Stop as reason:
        raise SystemExit('멈춥니다: %s' % reason)


def work(session, args):
    if args.mode == 'run':
        session.play()
        return
    session.connect()
    session.identify()
    if args.mode == 'rollback':
        say('되돌리기용 Dashboard를 설치합니다.')
        done = session.install('rollback')
        session.show(DASH, 'ROLLBACK')
        session.bundle()
        raise SystemExit(0 if done else 1)
    session.check_lost(session.history())
    session.close()


if __name__ == '__main__':
    main()
