#!/usr/bin/env python3
"""Host regression checks for the status-only tester diagnostic sanitizer."""
import json
from pathlib import Path
import sys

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


def main():
    tests = (
        ('valid 12-source / 46-signal catalog and field allowlist', test_valid_catalog_and_field_allowlist),
        ('malformed documents rejected', test_rejects_malformed_documents),
    )
    for name, test in tests:
        test()
        print('PASS %s' % name)
    print('2 sanitizer checks passed')


if __name__ == '__main__':
    try:
        main()
    except Exception as error:
        print('FAIL diagnostic sanitizer regression: %s' % error, file=sys.stderr)
        raise SystemExit(1)
