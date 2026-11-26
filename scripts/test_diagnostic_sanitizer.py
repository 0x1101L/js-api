#!/usr/bin/env python3
"""Host regression checks for both tester evidence sanitizers."""
import json
from pathlib import Path
import shlex
import sys
from types import SimpleNamespace
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import checks


def valid_diagnostic():
    source_ids = sorted(checks.EXPECTED_SOURCE_IDS)
    return {
        'format': checks.DIAGNOSTIC_FORMAT,
        'created_at_ms': 1795545600000,
        'device_identity': checks.EXPECTED_DEVICE_IDENTITY,
        'value_policy': checks.EXPECTED_VALUE_POLICY,
        'source_statuses': [
            {'source_id': source_id, 'state': 'READY'}
            for source_id in source_ids
        ],
        'signals': [
            {'signal_id': signal_id, 'state': 'NOT_RECEIVED', 'source_id': source_ids[0]}
            for signal_id in sorted(checks.EXPECTED_SIGNAL_IDS)
        ],
        'limits': list(checks.EXPECTED_LIMITS),
    }


def test_valid_catalog_and_field_allowlist():
    raw = valid_diagnostic()
    raw['untrusted_top_level'] = 'TOP_SECRET_42'
    raw['source_statuses'][0].update({
        'error_code': 'NO_CALLBACK',
        'extra': 'SOURCE_SECRET_42',
    })
    raw['source_statuses'][1]['error_code'] = 'UNKNOWN_PRIVATE_ERROR'
    raw['source_statuses'][2].update({
        'state': 'ERROR',
        'error_code': 'API_MISMATCH',
    })
    raw['signals'][0].update({
        'unit': 'km/h (app label; vehicle unit unverified)',
        'error_code': 'NO_SAMPLE',
        'value_type': 'Float',
        'received_at_ms': 1795545599000,
        'value': 'SIGNAL_SECRET_42',
        'raw_payload': 'PAYLOAD_SECRET_42',
        'extra': 'SIGNAL_EXTRA_SECRET_42',
    })
    raw['signals'][1].update({
        'unit': 'private unit',
        'error_code': 'UNKNOWN_PRIVATE_ERROR',
        'value_type': 'PrivateType',
        'received_at_ms': True,
    })
    raw['signals'][2].update({
        'state': 'NOT_RECEIVED',
        'error_code': 'SERVICE_UNAVAILABLE',
    })

    safe = checks.sanitize_diagnostic(raw)

    assert len(safe['source_statuses']) == 12
    assert {row['source_id'] for row in safe['source_statuses']} == checks.EXPECTED_SOURCE_IDS
    assert len(safe['signals']) == 46
    assert {row['signal_id'] for row in safe['signals']} == checks.EXPECTED_SIGNAL_IDS
    assert set(safe) == {
        'format', 'created_at_ms', 'device_identity', 'value_policy',
        'source_statuses', 'signals', 'limits',
    }
    safe_source = safe['source_statuses'][0]
    assert safe_source['error_code'] == 'NO_CALLBACK'
    assert safe['source_statuses'][2]['error_code'] == 'API_MISMATCH'
    assert set(safe_source) == {'source_id', 'state', 'error_code'}
    assert 'error_code' not in safe['source_statuses'][1]
    safe_signal = safe['signals'][0]
    assert safe_signal['unit'] == 'km/h (app label; vehicle unit unverified)'
    assert safe_signal['error_code'] == 'NO_SAMPLE'
    assert safe_signal['value_type'] == 'Float'
    assert safe_signal['received_at_ms'] == 1795545599000
    assert safe['signals'][2]['error_code'] == 'SERVICE_UNAVAILABLE'
    assert set(safe_signal) == {
        'signal_id', 'state', 'source_id', 'unit', 'error_code',
        'value_type', 'received_at_ms',
    }
    assert not any(key in safe['signals'][1] for key in (
        'unit', 'error_code', 'value_type', 'received_at_ms'))
    serialized = json.dumps(safe, sort_keys=True)
    for secret in ('TOP_SECRET_42', 'SOURCE_SECRET_42', 'SIGNAL_SECRET_42',
                   'PAYLOAD_SECRET_42', 'SIGNAL_EXTRA_SECRET_42',
                   'UNKNOWN_PRIVATE_ERROR', 'private unit', 'PrivateType'):
        assert secret not in serialized


def assert_rejected(name, raw):
    try:
        checks.sanitize_diagnostic(raw)
    except ValueError:
        return
    raise AssertionError('%s: malformed diagnostic was accepted' % name)


def test_rejects_malformed_documents():
    cases = (
        ('wrong format', lambda raw: raw.update({'format': 'unexpected'})),
        ('wrong device identity', lambda raw: raw.update({'device_identity': 'VIN-123'})),
        ('wrong value policy', lambda raw: raw.update({'value_policy': 'include values'})),
        ('wrong limits', lambda raw: raw['limits'].append('new unreviewed limit')),
        ('source array missing', lambda raw: raw.update({'source_statuses': None})),
        ('signal array missing', lambda raw: raw.update({'signals': None})),
        ('unknown source ID', lambda raw: raw['source_statuses'][0].update({'source_id': 'unknown-source'})),
        ('duplicate source ID', lambda raw: raw['source_statuses'][1].update({'source_id': raw['source_statuses'][0]['source_id']})),
        ('missing source ID', lambda raw: raw['source_statuses'].pop()),
        ('invalid source state', lambda raw: raw['source_statuses'][0].update({'state': 'PRIVATE_STATE'})),
        ('unknown signal ID', lambda raw: raw['signals'][0].update({'signal_id': 'unknown.signal'})),
        ('duplicate signal ID', lambda raw: raw['signals'][1].update({'signal_id': raw['signals'][0]['signal_id']})),
        ('missing signal ID', lambda raw: raw['signals'].pop()),
        ('invalid signal state', lambda raw: raw['signals'][0].update({'state': 'PRIVATE_STATE'})),
        ('invalid signal source reference', lambda raw: raw['signals'][0].update({'source_id': 'unknown-source'})),
        ('invalid creation timestamp', lambda raw: raw.update({'created_at_ms': 'not-a-timestamp'})),
        ('boolean creation timestamp', lambda raw: raw.update({'created_at_ms': True})),
        ('negative creation timestamp', lambda raw: raw.update({'created_at_ms': -1})),
    )
    assert_rejected('non-object root', None)
    for name, mutate in cases:
        raw = valid_diagnostic()
        mutate(raw)
        assert_rejected(name, raw)


def test_ja14_unknown_micom_callback_source_remains_rejected():
    raw = valid_diagnostic()
    callback = next(signal for signal in raw['signals']
                    if signal['signal_id'] == 'micom.speed_callback')
    callback.update({'state': 'NOT_RECEIVED', 'source_id': 'unknown',
                     'error_code': 'NO_SAMPLE'})
    assert_rejected('JA-14 unregistered MICOM callback source', raw)
    assert callback['source_id'] == 'unknown'


def test_status_only_collector_uses_shell_run_as_fallback():
    args = SimpleNamespace(package=checks.TESTER_PACKAGE,
                           file='vehicle-api-diagnostic-1795579257000.json',
                           adb='mock-adb', serial='explicit-test-target')
    payload = json.dumps(valid_diagnostic())
    responses = [
        {'exit_code': 1, 'stdout': '', 'stderr': 'PRIVATE exec-out detail'},
        {'exit_code': 0, 'stdout': args.file + '\n', 'stderr': ''},
        {'exit_code': None, 'stdout': '', 'stderr': 'PRIVATE timeout detail'},
        {'exit_code': 0, 'stdout': payload, 'stderr': ''},
    ]
    results = []
    with patch.object(checks, 'execute', side_effect=responses) as execute:
        collected = checks.collect_tester_dump(args, results)

    assert collected == {'file': args.file, 'content': checks.sanitize_diagnostic(valid_diagnostic())}
    assert execute.call_count == 4
    assert execute.call_args_list[0].args[1] == [
        args.adb, '-s', args.serial, 'exec-out', 'run-as', args.package,
        'ls', 'files']
    assert execute.call_args_list[1].args[1] == [
        args.adb, '-s', args.serial, 'shell',
        'run-as %s ls files' % shlex.quote(args.package)]
    assert execute.call_args_list[2].args[1] == [
        args.adb, '-s', args.serial, 'exec-out', 'run-as', args.package,
        'cat', 'files/' + args.file]
    assert execute.call_args_list[3].args[1] == [
        args.adb, '-s', args.serial, 'shell',
        'run-as %s cat %s' % (shlex.quote(args.package),
                              shlex.quote('files/' + args.file))]
    assert [result['name'] for result in results] == [
        'tester-files-shell-fallback', 'tester-diagnostic-shell-fallback',
        'tester-diagnostic']
    assert all(result['exit_code'] == 0 for result in results)
    serialized = json.dumps({'collected': collected, 'results': results}, sort_keys=True)
    assert 'PRIVATE' not in serialized


def test_status_only_collector_does_not_retry_invalid_json():
    args = SimpleNamespace(package=checks.TESTER_PACKAGE,
                           file='vehicle-api-diagnostic-1795579257000.json',
                           adb='mock-adb', serial='explicit-test-target')
    results = []
    with patch.object(checks, 'execute', side_effect=[
        {'exit_code': 0, 'stdout': args.file + '\n', 'stderr': ''},
        {'exit_code': 0, 'stdout': '{PRIVATE invalid JSON', 'stderr': ''},
    ]) as execute:
        assert checks.collect_tester_dump(args, results) is None
    assert execute.call_count == 2
    assert not any(result['name'].endswith('-shell-fallback') for result in results)
    assert 'PRIVATE' not in json.dumps(results)


def test_status_only_collector_hides_failed_transport_details():
    args = SimpleNamespace(package=checks.TESTER_PACKAGE, file=None,
                           adb='mock-adb', serial='explicit-test-target')
    results = []
    with patch.object(checks, 'execute', side_effect=[
        {'exit_code': 1, 'stdout': '', 'stderr': 'PRIVATE exec-out detail'},
        {'exit_code': 1, 'stdout': 'PRIVATE fallback output',
         'stderr': 'PRIVATE fallback detail'},
    ]) as execute:
        assert checks.collect_tester_dump(args, results) is None
    assert execute.call_count == 2
    assert results == [{
        'name': 'tester-files-shell-fallback', 'exit_code': 1, 'stdout': '',
        'stderr': 'Could not complete the run-as read via exec-out or shell.',
    }]
    assert 'PRIVATE' not in json.dumps(results)


def valid_first_test():
    return {
        'format': checks.FIRST_TEST_FORMAT,
        'session_started_at_utc_minute': '2026-11-25T13:00Z',
        'duration_seconds': 90,
        'bluetooth_sender': 'unauthenticated',
        'bluetooth_receiver_registration': 'registered',
        'odometer': {
            'comparison': 'match', 'source_id': 'hscan-read', 'access_state': 'AVAILABLE',
            'source_state': 'READY', 'value_type': 'Float',
            'unit': checks.FIRST_TEST_ODOMETER_UNIT,
        },
        'bluetooth_arrival_count': 5,
        'bluetooth_arrivals': [
            {'sequence': 1, 'elapsed_seconds': 1, 'playback_interpretation': 'unclassified'},
            {'sequence': 2, 'elapsed_seconds': 1, 'playback_interpretation': 'unclassified'},
            {'sequence': 3, 'elapsed_seconds': 20, 'playback_interpretation': 'playing'},
            {'sequence': 4, 'elapsed_seconds': 25, 'playback_interpretation': 'not_playing'},
            {'sequence': 5, 'elapsed_seconds': 30, 'playback_interpretation': 'widget_hidden'},
        ],
    }


def first_test_with_untrusted_fields():
    raw = valid_first_test()
    raw.update({'vin': 'VIN_SECRET', 'device_name': 'DEVICE_SECRET',
                'sender_package': 'SENDER_SECRET', 'sender_uid': 1001})
    raw['odometer'].update({'value': 146702.25, 'cluster_value': 146702,
                            'raw_value': {'distance': 146702.25}, 'received_at_ms': 1795545599000})
    raw['bluetooth_arrivals'][1].update({
        'artwork_raw_image': [31, 127], 'artwork_uri': 'ARTWORK_SECRET',
        'update_key': 1, 'unknown_extra': {'nested': 'UNKNOWN_SECRET'},
    })
    raw['bluetooth_arrivals'][2].update({
        'title': 'TITLE_SECRET', 'artist': 'ARTIST_SECRET', 'album': 'ALBUM_SECRET',
        'device_address': '01:23:45:67:89:ab', 'filename': 'FILE_SECRET',
        'extras': {'private': 'VALUE_SECRET'}, 'raw_payload': 'RAW_SECRET',
        'playing_state': True, 'invisible': False, 'audio_current_time': 90131,
    })
    return raw


def test_first_test_field_allowlist():
    assert checks.sanitize_first_test(first_test_with_untrusted_fields()) == valid_first_test()

    first = valid_first_test()
    first['odometer']['comparison'] = 'mismatch'
    assert checks.sanitize_first_test(first) == first
    first['odometer'] = {'comparison': 'not_comparable', 'source_id': 'hscan-read',
                         'access_state': 'NOT_REQUESTED'}
    first['bluetooth_arrivals'] = []
    first['bluetooth_arrival_count'] = 0
    assert checks.sanitize_first_test(first) == first


def test_first_test_bluetooth_arrival_bounds():
    detail_limit = checks.FIRST_TEST_MAX_ARRIVAL_DETAILS
    first = valid_first_test()
    first['bluetooth_arrival_count'] = detail_limit + 2
    first['bluetooth_arrivals'] = [
        {'sequence': sequence, 'elapsed_seconds': 20, 'playback_interpretation': 'playing'}
        for sequence in range(1, detail_limit + 1)
    ]
    assert checks.sanitize_first_test(first) == first
    first['bluetooth_arrivals'].pop()
    assert_first_test_rejected('incomplete capped arrival list', first)


def test_first_test_receiver_registration():
    raw = valid_first_test()
    assert checks.sanitize_first_test(raw)['bluetooth_receiver_registration'] == 'registered'
    raw['bluetooth_arrival_count'] = 0
    raw['bluetooth_arrivals'] = []
    assert checks.sanitize_first_test(raw) == raw

    raw['bluetooth_receiver_registration'] = 'registration_failed'
    raw['bluetooth_registration_error'] = 'PRIVATE_ERROR'
    safe = checks.sanitize_first_test(raw)
    del raw['bluetooth_registration_error']
    assert safe == raw

    # Reports from the initial v2 APK never reported registration.
    del raw['bluetooth_receiver_registration']
    assert checks.sanitize_first_test(raw) == raw


def test_legacy_first_test_transitions_remain_collectable():
    first = valid_first_test()
    first['format'] = checks.LEGACY_FIRST_TEST_FORMAT
    del first['bluetooth_arrival_count'], first['bluetooth_arrivals']
    del first['bluetooth_receiver_registration']
    first['bluetooth_transitions'] = [
        {'sequence': 1, 'elapsed_seconds': 1, 'state': 'playing'},
        {'sequence': 2, 'elapsed_seconds': 3, 'state': 'widget_hidden'},
    ]
    assert checks.sanitize_first_test(first) == first
    first['bluetooth_transitions'][1]['state'] = 'playing'
    assert_first_test_rejected('repeated legacy state', first)
    first['bluetooth_transitions'][1]['state'] = 'unclassified'
    assert_first_test_rejected('unclassified legacy state', first)


def assert_first_test_rejected(name, raw):
    try:
        checks.sanitize_first_test(raw)
    except ValueError:
        return
    raise AssertionError('%s: malformed first-test evidence was accepted' % name)


def test_rejects_malformed_first_test():
    cases = (
        ('absolute timestamp or private text', lambda raw: raw.update(
            session_started_at_utc_minute='2026-11-25T13:00:00Z PRIVATE')),
        ('impossible UTC minute', lambda raw: raw.update(
            session_started_at_utc_minute='2026-02-30T13:00Z')),
        ('duration as Boolean', lambda raw: raw.update(duration_seconds=True)),
        ('session limit', lambda raw: raw.update(duration_seconds=301)),
        ('unproven sender', lambda raw: raw.update(bluetooth_sender='trusted')),
        ('private registration result', lambda raw: raw.update(
            bluetooth_receiver_registration='PRIVATE')),
        ('null registration result', lambda raw: raw.update(bluetooth_receiver_registration=None)),
        ('failed registration with arrivals', lambda raw: raw.update(
            bluetooth_receiver_registration='registration_failed')),
        ('numeric comparison', lambda raw: raw['odometer'].update(comparison=146702.25)),
        ('unknown source', lambda raw: raw['odometer'].update(source_id='PRIVATE')),
        ('wrong access type', lambda raw: raw['odometer'].update(access_state=['AVAILABLE'])),
        ('private source state', lambda raw: raw['odometer'].update(source_state='PRIVATE')),
        ('private unit', lambda raw: raw['odometer'].update(unit='PRIVATE')),
        ('private type', lambda raw: raw['odometer'].update(value_type='PRIVATE')),
        ('match without access', lambda raw: raw['odometer'].update(access_state='ERROR')),
        ('match without a unit', lambda raw: raw['odometer'].pop('unit')),
        ('gapped sequence', lambda raw: raw['bluetooth_arrivals'][1].update(sequence=4)),
        ('boolean sequence', lambda raw: raw['bluetooth_arrivals'][0].update(sequence=True)),
        ('elapsed time as Boolean', lambda raw: raw['bluetooth_arrivals'][1].update(
            elapsed_seconds=True)),
        ('decreasing elapsed time', lambda raw: raw['bluetooth_arrivals'][2].update(
            elapsed_seconds=0)),
        ('elapsed time exceeds session', lambda raw: raw['bluetooth_arrivals'][2].update(
            elapsed_seconds=95)),
        ('private playback interpretation', lambda raw: raw['bluetooth_arrivals'][1].update(
            playback_interpretation='PRIVATE')),
        ('raw playing state omitted by projection', lambda raw: (
            raw['bluetooth_arrivals'][2].pop('playback_interpretation'),
            raw['bluetooth_arrivals'][2].update(playing_state=True))),
        ('missing arrival count', lambda raw: raw.pop('bluetooth_arrival_count')),
        ('Boolean arrival count', lambda raw: raw.update(bluetooth_arrival_count=True)),
        ('negative arrival count', lambda raw: raw.update(bluetooth_arrival_count=-1)),
        ('arrival count below the retained details', lambda raw: raw.update(bluetooth_arrival_count=4)),
        ('arrival count above the uncapped details', lambda raw: raw.update(bluetooth_arrival_count=6)),
        ('oversized arrival list', lambda raw: raw.update(bluetooth_arrivals=[{}] * 121)),
    )
    assert_first_test_rejected('status-only document', valid_diagnostic())
    assert_rejected('first-test document', valid_first_test())
    for name, mutate in cases:
        raw = valid_first_test()
        mutate(raw)
        assert_first_test_rejected(name, raw)


def test_first_test_collection_selects_exact_file_and_sanitizes():
    args = SimpleNamespace(file='vehicle-api-first-test-fb69c0a1-c860-4af3-951b-86d85ccf3601.json',
                           adb='mock-adb', serial='explicit-test-target')
    with patch.object(checks, 'execute', side_effect=[
        {'exit_code': 0, 'stdout': 'device\n'},
        {'exit_code': 0, 'stdout': json.dumps(first_test_with_untrusted_fields())},
    ]) as execute:
        assert checks.collect_first_test(args) == valid_first_test()
        assert execute.call_count == 2
        assert execute.call_args_list[0].args[1] == [
            args.adb, '-s', args.serial, 'get-state']
        assert execute.call_args_list[1].args[1] == [
            args.adb, '-s', args.serial, 'exec-out', 'run-as', checks.TESTER_PACKAGE,
            'cat', 'files/' + args.file]

    def assert_collection_rejected(filename, responses):
        with patch.object(checks, 'execute', side_effect=responses) as execute:
            try:
                checks.collect_first_test(SimpleNamespace(file=filename, adb=args.adb,
                                                          serial=args.serial))
            except ValueError as error:
                assert 'PRIVATE' not in str(error)
                assert execute.call_count == len(responses)
            else:
                raise AssertionError('malformed first-test collection was accepted')

    assert_collection_rejected('vehicle-api-diagnostic-123.json', [])
    assert_collection_rejected(args.file + '\n', [])
    assert_collection_rejected(args.file, [{'exit_code': 1, 'stdout': 'PRIVATE'}])
    assert_collection_rejected(args.file, [
        {'exit_code': 0, 'stdout': 'device\n'}, {'exit_code': 0, 'stdout': '{PRIVATE'}])


def main():
    tests = (
        ('valid 12-source / 46-signal catalog and field allowlist', test_valid_catalog_and_field_allowlist),
        ('malformed documents rejected', test_rejects_malformed_documents),
        ('JA-14 unknown MICOM callback source remains rejected',
         test_ja14_unknown_micom_callback_source_remains_rejected),
        ('status-only collector retries failed exec-out with shell run-as',
         test_status_only_collector_uses_shell_run_as_fallback),
        ('status-only collector does not retry schema failures',
         test_status_only_collector_does_not_retry_invalid_json),
        ('status-only collector hides failed transport details',
         test_status_only_collector_hides_failed_transport_details),
        ('first-test result and nested field allowlists', test_first_test_field_allowlist),
        ('first-test total arrivals and bounded detail rows', test_first_test_bluetooth_arrival_bounds),
        ('registration failure, success and legacy evidence remain distinct', test_first_test_receiver_registration),
        ('legacy first-test transitions remain readable', test_legacy_first_test_transitions_remain_collectable),
        ('malformed first-test evidence rejected', test_rejects_malformed_first_test),
        ('first-test collector selects exact file and sanitizes', test_first_test_collection_selects_exact_file_and_sanitizes),
    )
    for name, test in tests:
        test()
        print('PASS %s' % name)
    print('%d sanitizer checks passed' % len(tests))


if __name__ == '__main__':
    try:
        main()
    except Exception as error:
        print('FAIL diagnostic sanitizer regression: %s' % error, file=sys.stderr)
        raise SystemExit(1)
