#!/usr/bin/env python3
"""Ordered host checks and explicit-target read-only ADB preflight."""
import argparse
import datetime
import json
import os
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parent.parent
CHECKS = ('vehicle-api-core', 'hscan-read', 'hscan-mux-read', 'micom-read', 'provider-read',
          'provider-observe', 'hscan-diagnostic-broadcast', 'nmode-performance',
          'tappservice-read', 'vehicle-api-integration', 'hscan-tester',
          'diagnostic-sanitizer')
PROPS = ('ro.build.version.release', 'ro.build.version.sdk', 'ro.build.fingerprint',
         'ro.product.name', 'ro.product.model', 'ro.build.product',
         'ro.mobis.emobin', 'ro.mobis.targetdir', 'ro.daudio.telematics.features')
TESTER_PACKAGE = 'org.jsapi.tester'
DIAGNOSTIC_FORMAT = 'js-api-vehicle-diagnostic-v1'
DIAGNOSTIC_FILE = re.compile(r'^vehicle-api-diagnostic-([0-9]+)\.json$')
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


def collect_tester_dump(args, results):
    if not re.match(r'^[A-Za-z0-9_.]+$', args.package):
        results.append({'name': 'tester-package-check', 'exit_code': 1, 'stdout': '',
                        'stderr': 'The tester package name contains unsupported characters.'})
        return None
    listing = execute('tester-files', [args.adb, '-s', args.serial, 'exec-out', 'run-as',
                                      args.package, 'ls', 'files'], 15)
    if listing['exit_code'] != 0:
        results.append({'name': 'tester-files', 'exit_code': listing['exit_code'],
                        'stdout': '', 'stderr': 'Could not list tester files. Confirm the app is installed, debuggable, and was run.'})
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

    fetched = execute('tester-diagnostic', [args.adb, '-s', args.serial, 'exec-out', 'run-as',
                                           args.package, 'cat', 'files/' + filename], 20)
    if fetched['exit_code'] != 0:
        results.append({'name': 'tester-diagnostic', 'exit_code': fetched['exit_code'],
                        'stdout': '', 'stderr': 'Could not read the selected diagnostic JSON via run-as.'})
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
    args = parser.parse_args()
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
            if name == 'diagnostic-sanitizer':
                command = [sys.executable, str(ROOT / 'scripts' / 'test_diagnostic_sanitizer.py')]
            else:
                command = ['sh', str(ROOT / 'prototype' / name / 'check.sh')]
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
