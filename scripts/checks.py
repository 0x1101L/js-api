#!/usr/bin/env python3
"""Ordered host checks and explicit-target read-only ADB preflight."""
import argparse
import datetime
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import sys

ROOT = Path(__file__).resolve().parent.parent
MODULE_GROUPS = {'vehicle-api-core': 'library', 'vehicle-api-integration': 'library',
                 'hscan-tester': 'apps'}
CHECKS = ('vehicle-api-core', 'hscan-read', 'hscan-mux-read', 'micom-read', 'provider-read',
          'provider-observe', 'hscan-diagnostic-broadcast', 'nmode-performance',
          'tappservice-read', 'vehicle-api-integration', 'hscan-tester',
          'diagnostic-sanitizer', 'field-session')
PROPS = ('ro.build.version.release', 'ro.build.version.sdk', 'ro.build.fingerprint',
         'ro.product.name', 'ro.product.model', 'ro.build.product',
         'ro.mobis.emobin', 'ro.mobis.targetdir', 'ro.daudio.telematics.features')
TESTER_PACKAGE = 'org.jsapi.tester'
DIAGNOSTIC_FORMAT = 'js-api-vehicle-diagnostic-v1'
DIAGNOSTIC_FILE = re.compile(r'^vehicle-api-diagnostic-([0-9]+)\.json$')
FIRST_TEST_FORMAT = 'js-api-first-test-evidence-v2'
LEGACY_FIRST_TEST_FORMAT = 'js-api-first-test-evidence-v1'
FIRST_TEST_FILE = re.compile(
    r'vehicle-api-first-test-[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}'
    r'-[89ab][0-9a-f]{3}-[0-9a-f]{12}\.json')
FIRST_TEST_ODOMETER_UNIT = 'km (app label; vehicle unit unverified)'
LEGACY_FIRST_TEST_AUDIO_STATES = ('playing', 'not_playing', 'widget_hidden')
FIRST_TEST_PLAYBACK_INTERPRETATIONS = LEGACY_FIRST_TEST_AUDIO_STATES + ('unclassified',)
FIRST_TEST_RECEIVER_REGISTRATIONS = ('registered', 'registration_failed')
FIRST_TEST_SESSION_SECONDS = 300
FIRST_TEST_MAX_ARRIVAL_DETAILS = 120
EXPECTED_SOURCE_IDS = frozenset((
    'hscan-read', 'micom-read', 'provider-read', 'provider-observe',
    'hscan-diagnostic-broadcast', 'tappservice-read', 'hscan-mux-read',
    'nmode-performance', 'climate-datc', 'body-bcm', 'nmode-app-surface',
    'media-bluetooth'))
EXPECTED_SIGNAL_IDS = frozenset((
    'hscan.speed', 'hscan.odometer', 'hscan.instant_fuel_economy',
    'hscan.fuel_display_raw', 'hscan.distance_empty_raw', 'hscan.gear_position_raw',
    'hscan.engine_running_time_raw', 'hscan.low_fuel_warn_raw', 'hscan.low_fuel_mil_raw',
    'hscan.engine_mil_raw', 'micom.speed', 'micom.speed_callback', 'micom.gear_raw',
    'micom.parking', 'micom.ignition', 'provider.vehicle_info.summary',
    'provider.can_id.summary', 'provider.observe.vehicle_info.change_count',
    'broadcast.hscan_diagnostic.latest', 'broadcast.engine_idle.latest',
    'tappservice.service_status_raw', 'tappservice.gps_detail_time',
    'hscan_mux.bytes_received', 'nmode.rpm_named_input', 'nmode.tqi_input',
    'nmode.tqi_acor_input', 'nmode.amp_can_input', 'nmode.boost_pressure_input',
    'nmode.multiplier_code', 'nmode.torque_standard_update', 'climate.datc_status',
    'climate.temperatures_changed', 'climate.driver_temperature_display',
    'climate.outside_temperature_display', 'body.door_state_callback',
    'body.trunk_state', 'body.hood_state', 'body.airbag_raw_status',
    'nmode.display.power', 'nmode.display.torque', 'nmode.display.turbo',
    'nmode.gforce.callback_input', 'nmode.oil_coolant_temperature.callback_input',
    'media.bluetooth.phone.connection', 'media.bluetooth.phone.signal',
    'media.bluetooth.audio.widget'))
SOURCE_STATES = frozenset(('INITIALIZING', 'READY', 'UNAVAILABLE',
                           'PERMISSION_DENIED', 'ERROR', 'CLOSED'))
SIGNAL_STATES = frozenset(('AVAILABLE', 'NOT_RECEIVED', 'STALE', 'UNSUPPORTED',
                           'PERMISSION_DENIED', 'ERROR', 'CLOSED'))
SAFE_ERROR_CODES = frozenset((
    'ACCESS_PATH_UNVERIFIED', 'ADAPTER_CLOSED', 'API_MISMATCH', 'BIND_OR_READ_PENDING',
    'BIND_REJECTED', 'BLUETOOTH_REQUIRED', 'CONNECT_TIMEOUT',
    'CONNECT_OR_READ_PENDING', 'COORDINATOR_CLOSED', 'INVALID_SAMPLE',
    'INVALID_URI', 'IPC_VALUE_UNSUPPORTED', 'MALFORMED_BROADCAST',
    'NO_BROADCAST', 'NO_CALLBACK', 'NO_CHANGE_NOTIFICATION',
    'NO_EVENT_PRODUCER', 'NO_SAMPLE', 'NO_UPDATE_IN_CALLBACK', 'NULL_CURSOR',
    'NULL_RESULT', 'OBSERVER_NOT_REGISTERED', 'PERMISSION_DENIED',
    'PROVIDER_ERROR', 'READ_TIMEOUT', 'RECEIVER_NOT_REGISTERED',
    'REGISTER_FAILED', 'SERVICE_DISCONNECTED', 'SERVICE_UNAVAILABLE',
    'SIGNAL_NOT_REGISTERED', 'SOURCE_CLOSED', 'SOURCE_NOT_REGISTERED',
    'SOURCE_UNAVAILABLE', 'STREAM_EOF', 'UNREGISTER_FAILED',
    'WAITING_FOR_SERVICE', 'NULL_POINTER_EXCEPTION', 'ILLEGAL_ARGUMENT_EXCEPTION',
    'ILLEGAL_STATE_EXCEPTION', 'UNSUPPORTED_OPERATION_EXCEPTION',
    'CLASS_CAST_EXCEPTION', 'NO_SUCH_METHOD_EXCEPTION', 'NO_SUCH_FIELD_ERROR',
    'IO_EXCEPTION', 'INTERRUPTED_EXCEPTION', 'LINKAGE_ERROR', 'REMOTE_EXCEPTION'))
SAFE_UNITS = frozenset((
    'km/h (app label; vehicle unit unverified)',
    'km (app label; vehicle unit unverified)',
    'km/L (app label; vehicle unit unverified)',
    'km/h (legacy API label; vehicle unit unverified)',
    'application input; unit unverified',
    'conditional application input; unit unverified',
    'row/column counts only; row contents omitted', 'change notifications',
    'bytes in one stream chunk; frame boundaries unknown'))
SAFE_VALUE_TYPES = frozenset((
    'Integer', 'Long', 'Byte', 'Boolean', 'Float', 'String',
    'ProviderProbeSummary', 'DiagnosticBroadcastEvent', 'PhoneConnectionEvent',
    'PhoneSignalEvent', 'WidgetEvent'))
EXPECTED_DEVICE_IDENTITY = 'not independently verified'
EXPECTED_VALUE_POLICY = 'signal values, provider rows, Binder strings, and socket bytes omitted'
EXPECTED_LIMITS = (
    'registration does not prove callback delivery',
    'successful reads do not verify vehicle meaning or freshness',
    'broadcast sender is not authenticated',
    'hscan_mux bytes are not decoded or retained',
    'nmode decoder has no OEM event producer')


def execute(name, argv, timeout=30):
    try:
        p = subprocess.run(argv, cwd=str(ROOT), stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                           text=True, errors='replace', timeout=timeout)
        return {'name': name, 'exit_code': p.returncode, 'stdout': p.stdout, 'stderr': p.stderr}
    except subprocess.TimeoutExpired as e:
        def decode(value):
            return value.decode('utf-8', 'replace') if isinstance(value, bytes) else (value or '')
        return {'name': name, 'exit_code': None, 'stdout': decode(e.stdout),
                'stderr': decode(e.stderr) + '\nTimed out after %s seconds' % timeout}
    except OSError as e:
        return {'name': name, 'exit_code': None, 'stdout': '', 'stderr': str(e)}


def safe_string(value, maximum=256):
    if not isinstance(value, str):
        return None
    return value[:maximum]


def sanitize_diagnostic(raw):
    """Keep only the tester's status-only schema; never copy arbitrary app fields."""
    if not isinstance(raw, dict) or raw.get('format') != DIAGNOSTIC_FORMAT:
        raise ValueError('Unsupported or malformed tester diagnostic JSON.')
    if raw.get('device_identity') != EXPECTED_DEVICE_IDENTITY:
        raise ValueError('Diagnostic JSON has unexpected device identity metadata.')
    if raw.get('value_policy') != EXPECTED_VALUE_POLICY:
        raise ValueError('Diagnostic JSON has unexpected value policy metadata.')
    if raw.get('limits') != list(EXPECTED_LIMITS):
        raise ValueError('Diagnostic JSON has unexpected limitation metadata.')
    source_statuses = raw.get('source_statuses')
    signals = raw.get('signals')
    if not isinstance(source_statuses, list) or not isinstance(signals, list):
        raise ValueError('Diagnostic JSON is missing source_statuses or signals arrays.')

    safe_sources = []
    for source in source_statuses:
        if not isinstance(source, dict):
            raise ValueError('Diagnostic source entry is malformed.')
        row = {}
        source_id = safe_string(source.get('source_id'))
        state = safe_string(source.get('state'))
        if source_id not in EXPECTED_SOURCE_IDS or state not in SOURCE_STATES:
            raise ValueError('Diagnostic source entry is missing its ID or state.')
        row = {'source_id': source_id, 'state': state}
        error_code = safe_string(source.get('error_code'))
        if error_code in SAFE_ERROR_CODES:
            row['error_code'] = error_code
        safe_sources.append(row)

    source_ids = [row['source_id'] for row in safe_sources]
    if len(source_ids) != len(EXPECTED_SOURCE_IDS) or set(source_ids) != EXPECTED_SOURCE_IDS:
        raise ValueError('Expected the 12 integrated source IDs; found %d.' % len(source_ids))

    safe_signals = []
    for signal in signals:
        if not isinstance(signal, dict):
            raise ValueError('Diagnostic signal entry is malformed.')
        signal_id = safe_string(signal.get('signal_id'))
        state = safe_string(signal.get('state'))
        source_id = safe_string(signal.get('source_id'))
        if signal_id not in EXPECTED_SIGNAL_IDS or state not in SIGNAL_STATES:
            raise ValueError('Diagnostic signal entry has an unexpected ID or state.')
        if source_id not in EXPECTED_SOURCE_IDS:
            raise ValueError('Diagnostic signal entry has an unexpected source ID.')
        row = {'signal_id': signal_id, 'state': state, 'source_id': source_id}
        unit = safe_string(signal.get('unit'))
        if unit in SAFE_UNITS:
            row['unit'] = unit
        error_code = safe_string(signal.get('error_code'))
        if error_code in SAFE_ERROR_CODES:
            row['error_code'] = error_code
        value_type = safe_string(signal.get('value_type'))
        if value_type in SAFE_VALUE_TYPES:
            row['value_type'] = value_type
        timestamp = signal.get('received_at_ms')
        if (isinstance(timestamp, int) and not isinstance(timestamp, bool)
                and 0 <= timestamp <= 253402300799999):
            row['received_at_ms'] = timestamp
        safe_signals.append(row)

    created_at = raw.get('created_at_ms')
    if (not isinstance(created_at, int) or isinstance(created_at, bool)
            or not 0 <= created_at <= 253402300799999):
        raise ValueError('Diagnostic JSON has an invalid creation timestamp.')
    signal_ids = [row['signal_id'] for row in safe_signals]
    if len(signal_ids) != len(EXPECTED_SIGNAL_IDS) or set(signal_ids) != EXPECTED_SIGNAL_IDS:
        raise ValueError('Expected the complete diagnostic signal catalog; found %d.' % len(signal_ids))
    return {
        'format': DIAGNOSTIC_FORMAT,
        'created_at_ms': created_at,
        'device_identity': EXPECTED_DEVICE_IDENTITY,
        'value_policy': EXPECTED_VALUE_POLICY,
        'source_statuses': safe_sources,
        'signals': safe_signals,
        'limits': list(EXPECTED_LIMITS),
    }


def read_tester_run_as(args, name, remote_arguments, timeout):
    target = [args.adb, '-s', args.serial]
    command = target + ['exec-out', 'run-as', args.package] + remote_arguments
    result = execute(name, command, timeout)
    if result['exit_code'] == 0:
        return result, False

    remote_command = ' '.join(shlex.quote(value)
                              for value in ['run-as', args.package] + remote_arguments)
    fallback = execute(name, target + ['shell', remote_command], timeout)
    return fallback, True


def record_shell_fallback(results, name, result):
    succeeded = result['exit_code'] == 0
    results.append({
        'name': name + '-shell-fallback',
        'exit_code': result['exit_code'],
        'stdout': 'Shell run-as fallback succeeded.' if succeeded else '',
        'stderr': '' if succeeded else 'Could not complete the run-as read via exec-out or shell.',
    })


def collect_tester_dump(args, results):
    if not re.match(r'^[A-Za-z0-9_.]+$', args.package):
        results.append({'name': 'tester-package-check', 'exit_code': 1, 'stdout': '',
                        'stderr': 'The tester package name contains unsupported characters.'})
        return None
    listing, listing_fallback = read_tester_run_as(
        args, 'tester-files', ['ls', 'files'], 15)
    if listing_fallback:
        record_shell_fallback(results, 'tester-files', listing)
    if listing['exit_code'] != 0:
        return None

    candidates = []
    for line in listing['stdout'].splitlines():
        name = line.strip()
        match = DIAGNOSTIC_FILE.match(name)
        if match:
            candidates.append((int(match.group(1)), name))
    if args.file:
        if not DIAGNOSTIC_FILE.match(args.file):
            results.append({'name': 'tester-file-check', 'exit_code': 1, 'stdout': '',
                            'stderr': 'The requested file name is not a tester diagnostic JSON file.'})
            return None
        filename = args.file
        if filename not in [item[1] for item in candidates]:
            results.append({'name': 'tester-file-check', 'exit_code': 1, 'stdout': '',
                            'stderr': 'The requested diagnostic file is not present in the tester app.'})
            return None
    elif candidates:
        filename = max(candidates)[1]
    else:
        results.append({'name': 'tester-file-check', 'exit_code': 1, 'stdout': '',
                        'stderr': 'No diagnostic JSON was found. Open the tester and run its full scan first.'})
        return None

    fetched, fetch_fallback = read_tester_run_as(
        args, 'tester-diagnostic', ['cat', 'files/' + filename], 20)
    if fetch_fallback:
        record_shell_fallback(results, 'tester-diagnostic', fetched)
    if fetched['exit_code'] != 0:
        return None
    try:
        safe_dump = sanitize_diagnostic(json.loads(fetched['stdout']))
    except (ValueError, json.JSONDecodeError) as e:
        results.append({'name': 'tester-diagnostic', 'exit_code': 1, 'stdout': '',
                        'stderr': str(e)})
        return None

    results.append({'name': 'tester-diagnostic', 'exit_code': 0,
                    'stdout': 'Validated 12 integrated sources and %d signal entries; values and raw payloads were omitted.' % len(safe_dump['signals']),
                    'stderr': ''})
    return {'file': filename, 'content': safe_dump}


def sanitize_first_test(raw):
    """Project a first-test result onto fixed fields and enumerated values."""
    if not isinstance(raw, dict) or raw.get('format') not in (
            FIRST_TEST_FORMAT, LEGACY_FIRST_TEST_FORMAT):
        raise ValueError('Unsupported or malformed first-test evidence JSON.')
    started_at = raw.get('session_started_at_utc_minute')
    if not isinstance(started_at, str) or not re.fullmatch(
            r'[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}Z', started_at):
        raise ValueError('First-test session start must have UTC minute precision.')
    try:
        datetime.datetime.strptime(started_at, '%Y-%m-%dT%H:%MZ')
    except ValueError:
        raise ValueError('First-test session start must be a valid UTC minute.') from None
    duration = raw.get('duration_seconds')
    if type(duration) is not int or not 0 <= duration <= FIRST_TEST_SESSION_SECONDS:
        raise ValueError('First-test session duration is out of range.')
    if raw.get('bluetooth_sender') != 'unauthenticated':
        raise ValueError('First-test evidence must identify the broadcast sender as unauthenticated.')

    odometer = raw.get('odometer')
    if not isinstance(odometer, dict) or odometer.get('source_id') != 'hscan-read':
        raise ValueError('First-test odometer must reference the HSCAN read source.')
    comparison = odometer.get('comparison')
    access = odometer.get('access_state')
    if comparison not in ('match', 'mismatch', 'not_comparable') or (
            not isinstance(access, str) or access not in SIGNAL_STATES | {'NOT_REQUESTED'}):
        raise ValueError('First-test odometer comparison or access state is invalid.')
    safe_odometer = {'comparison': comparison, 'source_id': 'hscan-read', 'access_state': access}
    for name, allowlist in (('value_type', ('Float',)), ('unit', (FIRST_TEST_ODOMETER_UNIT,)),
                            ('source_state', SOURCE_STATES)):
        if name in odometer:
            value = odometer[name]
            if not isinstance(value, str) or value not in allowlist:
                raise ValueError('First-test odometer metadata is invalid.')
            safe_odometer[name] = value
    if comparison != 'not_comparable' and (
            access != 'AVAILABLE' or 'value_type' not in safe_odometer
            or 'unit' not in safe_odometer):
        raise ValueError('First-test odometer comparison requires a labeled available reading.')
    if access == 'NOT_REQUESTED' and len(safe_odometer) != 3:
        raise ValueError('First-test odometer metadata requires a read attempt.')

    safe = {
        'format': raw['format'],
        'session_started_at_utc_minute': started_at,
        'duration_seconds': duration,
        'bluetooth_sender': 'unauthenticated',
        'odometer': safe_odometer,
    }
    if raw['format'] == LEGACY_FIRST_TEST_FORMAT:
        # The older report describes deduplicated states. It cannot establish arrival counts.
        safe['bluetooth_transitions'] = sanitize_first_test_audio(
            raw.get('bluetooth_transitions'), duration, 'state', LEGACY_FIRST_TEST_AUDIO_STATES)
        return safe

    arrivals = sanitize_first_test_audio(raw.get('bluetooth_arrivals'), duration,
                                         'playback_interpretation',
                                         FIRST_TEST_PLAYBACK_INTERPRETATIONS)
    count = raw.get('bluetooth_arrival_count')
    if (type(count) is not int or not 0 <= count <= (1 << 63) - 1
            or len(arrivals) != min(count, FIRST_TEST_MAX_ARRIVAL_DETAILS)):
        raise ValueError('First-test Bluetooth arrival count does not match the retained details.')
    # Early v2 reports did not record the outcome of registration.
    if 'bluetooth_receiver_registration' in raw:
        registration = raw['bluetooth_receiver_registration']
        if registration not in FIRST_TEST_RECEIVER_REGISTRATIONS:
            raise ValueError('First-test Bluetooth receiver registration result is invalid.')
        if registration == 'registration_failed' and count != 0:
            raise ValueError('Failed Bluetooth receiver registration cannot have arrivals.')
        safe['bluetooth_receiver_registration'] = registration
    safe['bluetooth_arrival_count'] = count
    safe['bluetooth_arrivals'] = arrivals
    return safe


def sanitize_first_test_audio(events, duration, interpretation_key, interpretations):
    if not isinstance(events, list) or len(events) > FIRST_TEST_MAX_ARRIVAL_DETAILS:
        raise ValueError('First-test Bluetooth event list is malformed or too long.')
    safe_events = []
    last_elapsed = 0
    last_state = None
    for sequence, item in enumerate(events, 1):
        if not isinstance(item, dict):
            raise ValueError('First-test Bluetooth event entry is malformed.')
        if type(item.get('sequence')) is not int or item['sequence'] != sequence:
            raise ValueError('First-test Bluetooth events must have consecutive sequence numbers.')
        elapsed = item.get('elapsed_seconds')
        if (type(elapsed) is not int or not last_elapsed <= elapsed <= duration
                or elapsed >= FIRST_TEST_SESSION_SECONDS):
            raise ValueError('First-test Bluetooth event is outside the ordered session window.')
        state = item.get(interpretation_key)
        if state not in interpretations or (interpretation_key == 'state' and state == last_state):
            raise ValueError('First-test Bluetooth event has an invalid interpretation.')
        safe_events.append({'sequence': sequence, 'elapsed_seconds': elapsed,
                            interpretation_key: state})
        last_elapsed = elapsed
        last_state = state
    return safe_events


def collect_first_test(args):
    """Read a single explicitly named result for an explicitly selected target."""
    filename = args.file
    if FIRST_TEST_FILE.fullmatch(filename) is None:
        raise ValueError('Select the exact first-test JSON file name shown by the tester.')
    target = [args.adb, '-s', args.serial]
    state = execute('first-test-target', target + ['get-state'], 15)
    if state['exit_code'] != 0 or state['stdout'].strip() != 'device':
        raise ValueError('The explicit ADB target is unreachable or unauthorized.')
    fetched = execute('first-test-evidence', target + [
        'exec-out', 'run-as', TESTER_PACKAGE, 'cat', 'files/' + filename], 20)
    if fetched['exit_code'] != 0:
        raise ValueError('Could not read the selected first-test evidence via run-as.')
    if len(fetched['stdout']) > 16_384:
        raise ValueError('The selected first-test evidence file is too large.')
    try:
        raw = json.loads(fetched['stdout'])
    except (ValueError, RecursionError):
        raise ValueError('The selected first-test evidence is not valid JSON.') from None
    return sanitize_first_test(raw)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest='mode', required=True)
    host = sub.add_parser('host')
    host.add_argument('--output', required=True, help='JSON result file')
    adb = sub.add_parser('adb-preflight')
    adb.add_argument('--serial', required=True, help='explicitly identified vehicle ADB serial')
    adb.add_argument('--conditions', required=True, help='vehicle state and test conditions')
    adb.add_argument('--adb', default=os.environ.get('ADB', 'adb'))
    adb.add_argument('--output', required=True, help='JSON result file; may contain identifying information')
    collect = sub.add_parser('adb-collect')
    collect.add_argument('--serial', required=True)
    collect.add_argument('--conditions', required=True)
    collect.add_argument('--adb', default=os.environ.get('ADB', 'adb'))
    collect.add_argument('--package', default=TESTER_PACKAGE,
                         help='debuggable tester package (default: %(default)s)')
    collect.add_argument('--file', help='exact diagnostic JSON file name shown by the tester; defaults to newest')
    collect.add_argument('--output', required=True)
    first_test = sub.add_parser('adb-collect-first-test',
                                help='collect opt-in odometer and Bluetooth evidence')
    first_test.add_argument('--serial', required=True, help='explicit vehicle ADB serial')
    first_test.add_argument('--file', required=True, help='exact first-test JSON file name from the tester')
    first_test.add_argument('--adb', default=os.environ.get('ADB', 'adb'))
    first_test.add_argument('--output', required=True, help='new, sanitized evidence JSON file')
    args = parser.parse_args()
    if args.mode == 'adb-collect-first-test':
        try:
            result = collect_first_test(args)
            output = Path(args.output)
            output.parent.mkdir(parents=True, exist_ok=True)
            with output.open('x', encoding='utf-8') as f:
                json.dump(result, f, ensure_ascii=False, indent=2)
                f.write('\n')
        except (ValueError, OSError) as error:
            print(str(error), file=sys.stderr)
            return 1
        print('Saved %s' % output)
        return 0
    record = {'format': 'js-api-checks-v1', 'mode': args.mode,
              'started_at': datetime.datetime.now().astimezone().isoformat(),
              'conditions': getattr(args, 'conditions', 'host API 17 compile and fake tests'),
              'test': 'vehicle-api-diagnostic' if args.mode == 'adb-collect' else None,
              'package': args.package if args.mode == 'adb-collect' else None,
              'results': []}
    results = record['results']
    if args.mode == 'host':
        for name in CHECKS:
            print('Checking', name, flush=True)
            if name in ('diagnostic-sanitizer', 'field-session'):
                command = [sys.executable, str(ROOT / 'scripts' / ('test_' + name.replace('-', '_') + '.py'))]
            else:
                command = ['sh', str(ROOT / MODULE_GROUPS.get(name, 'probes') / name / 'check.sh')]
            results.append(execute(name, command, 120))
    else:
        # Do not save the device list or serial: the caller confirms the target explicitly.
        listing = execute('adb-device-list', [args.adb, 'devices'], 15)
        if listing['exit_code'] != 0:
            results.append({'name': 'adb-device-list', 'exit_code': listing['exit_code'],
                            'stdout': '', 'stderr': 'Could not query the ADB device list.'})
        else:
            devices = [line.split() for line in listing['stdout'].splitlines()[1:] if line.strip()]
            matches = [row for row in devices if len(row) >= 2 and row[0] == args.serial]
            if len(matches) != 1 or matches[0][1] != 'device':
                results.append({'name': 'target-check', 'exit_code': 1, 'stdout': '',
                                'stderr': 'Explicit target absent, unauthorized, offline, or ambiguous.'})
            else:
                results.append({'name': 'target-check', 'exit_code': 0, 'stdout': 'Explicit target is online. Vehicle identity remains user-confirmed.', 'stderr': ''})
                if args.mode == 'adb-preflight':
                    for key in PROPS:
                        results.append(execute('property:' + key, [args.adb, '-s', args.serial, 'shell', 'getprop', key]))
                    for name, command in [('features', ['pm', 'list', 'features']), ('service-list', ['service', 'list'])]:
                        results.append(execute(name, [args.adb, '-s', args.serial, 'shell'] + command))
                else:
                    record['diagnostic_dump'] = collect_tester_dump(args, results)
                    if any(result['name'].endswith('-shell-fallback') for result in results):
                        record['mode'] = 'adb-collect-shell-fallback'
    record['finished_at'] = datetime.datetime.now().astimezone().isoformat()
    record['interpretation'] = {
        'host': 'Host compilation/fakes do not prove device behavior.',
        'adb-preflight': 'Preflight shell access alone proves no app access or vehicle values. Review output for identifying build properties before sharing.',
        'adb-collect': 'This reads the tester app status-only diagnostic JSON. It does not issue vehicle commands; successful reads do not prove vehicle meaning or freshness.'
    }[args.mode]
    output = Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    with output.open('x', encoding='utf-8') as f:
        json.dump(record, f, ensure_ascii=False, indent=2)
        f.write('\n')
    failures = sum(item['exit_code'] != 0 for item in results)
    print('Saved %s; %d checks, %d failed' % (output, len(results), failures))
    return 1 if failures else 0

if __name__ == '__main__':
    sys.exit(main())
