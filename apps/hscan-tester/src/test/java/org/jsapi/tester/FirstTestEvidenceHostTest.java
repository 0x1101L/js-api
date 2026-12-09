package org.jsapi.tester;

import android.content.Intent;
import android.os.Bundle;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;
import org.jsapi.integration.MediaBluetoothVehicleDataSource;
import org.jsapi.tester.FirstTestEvidence.AudioReceiverRegistration;
import org.jsapi.tester.FirstTestEvidence.Comparison;
import org.jsapi.tester.FirstTestEvidence.PlaybackInterpretation;

/** Checks the production evidence projection and serializer on the host. */
public final class FirstTestEvidenceHostTest {
    public static void main(String[] args) {
        verifyEvidence();
        verifyUnavailableOdometer();
        verifyReceiverRegistration();
        verifyInterpretations();
        verifyArrivalBounds();
        System.out.println("5 Tester first-test evidence checks passed");
    }

    private static void verifyEvidence() {
        FirstTestEvidence evidence = new FirstTestEvidence(59_999L, AudioReceiverRegistration.registered);
        Float sample = Float.valueOf(146702.25f);
        SignalReading<?> reading = SignalReading.available(
                FirstTestEvidence.ODOMETER_SIGNAL, sample, "PRIVATE_RAW",
                FirstTestEvidence.ODOMETER_UNIT, FirstTestEvidence.ODOMETER_SOURCE, 57_123L);
        equal(sample, evidence.observeOdometer(reading, SourceStatus.State.READY));
        evidence.compare(Comparison.match);
        Intent actionOnly = new Intent(MediaBluetoothVehicleDataSource.AUDIO_WIDGET_ACTION);
        equal(PlaybackInterpretation.unclassified, evidence.observeAudioBroadcast(actionOnly, 0));
        Bundle artwork = new Bundle();
        artwork.put("update_key", 1);
        artwork.put("artwork_raw_image", new byte[] { 31, 127 });
        artwork.put("unrecognized", "PRIVATE_ARTWORK_EXTRA");
        Intent artworkOnly = new Intent(MediaBluetoothVehicleDataSource.AUDIO_WIDGET_ACTION)
                .setExtras(artwork);
        equal(PlaybackInterpretation.unclassified, evidence.observeAudioBroadcast(artworkOnly, 999));
        equal(PlaybackInterpretation.playing, evidence.observeAudioBroadcast(widget(null, true), 1000));
        equal(PlaybackInterpretation.playing, evidence.observeAudioBroadcast(widget(false, 1), 1500));
        equal(PlaybackInterpretation.unclassified,
                evidence.observeAudioBroadcast(widget(false, "PRIVATE_ARTIST"), 2000));
        equal(PlaybackInterpretation.not_playing,
                evidence.observeAudioBroadcast(widget(false, 0), 2050));
        equal(PlaybackInterpretation.widget_hidden,
                evidence.observeAudioBroadcast(widget(true, true), 2090));
        equal(7L, evidence.audioArrivalCount());
        String expected = "{\n"
                + "  \"format\":\"js-api-first-test-evidence-v2\",\n"
                + "  \"session_started_at_utc_minute\":\"1970-01-01T00:00Z\",\n"
                + "  \"duration_seconds\":2,\n"
                + "  \"bluetooth_sender\":\"unauthenticated\",\n"
                + "  \"bluetooth_receiver_registration\":\"registered\",\n"
                + "  \"odometer\":{\"comparison\":\"match\",\"source_id\":\"hscan-read\","
                + "\"access_state\":\"AVAILABLE\",\"source_state\":\"READY\","
                + "\"value_type\":\"Float\",\"unit\":\"km (app label; vehicle unit unverified)\"},\n"
                + "  \"bluetooth_arrival_count\":7,\n"
                + "  \"bluetooth_arrivals\":[\n"
                + "    {\"sequence\":1,\"elapsed_seconds\":0,\"playback_interpretation\":\"unclassified\"},\n"
                + "    {\"sequence\":2,\"elapsed_seconds\":0,\"playback_interpretation\":\"unclassified\"},\n"
                + "    {\"sequence\":3,\"elapsed_seconds\":1,\"playback_interpretation\":\"playing\"},\n"
                + "    {\"sequence\":4,\"elapsed_seconds\":1,\"playback_interpretation\":\"playing\"},\n"
                + "    {\"sequence\":5,\"elapsed_seconds\":2,\"playback_interpretation\":\"unclassified\"},\n"
                + "    {\"sequence\":6,\"elapsed_seconds\":2,\"playback_interpretation\":\"not_playing\"},\n"
                + "    {\"sequence\":7,\"elapsed_seconds\":2,\"playback_interpretation\":\"widget_hidden\"}\n"
                + "  ]\n}\n";
        equal(expected, evidence.toJson(2));
    }

    private static void verifyUnavailableOdometer() {
        FirstTestEvidence evidence = new FirstTestEvidence(0L, AudioReceiverRegistration.registered);
        SignalReading<?> denied = SignalReading.unavailable(
                FirstTestEvidence.ODOMETER_SIGNAL, FirstTestEvidence.ODOMETER_SOURCE, 0L,
                SignalState.PERMISSION_DENIED, "PRIVATE_CODE", "PRIVATE_DETAIL");
        equal(null, evidence.observeOdometer(denied, SourceStatus.State.PERMISSION_DENIED));
        evidence.compare(Comparison.mismatch);
        String unavailable = evidence.toJson(0);
        contains(unavailable, "\"comparison\":\"not_comparable\"");
        contains(unavailable, "\"access_state\":\"PERMISSION_DENIED\"");
        contains(unavailable, "\"source_state\":\"PERMISSION_DENIED\"");
        equal(false, unavailable.contains("PRIVATE"));

        SignalReading<Float> invalid = SignalReading.available(
                FirstTestEvidence.ODOMETER_SIGNAL, Float.POSITIVE_INFINITY, null,
                FirstTestEvidence.ODOMETER_UNIT, FirstTestEvidence.ODOMETER_SOURCE, 0L);
        equal(null, evidence.observeOdometer(invalid, SourceStatus.State.READY));
        evidence.compare(Comparison.match);
        contains(evidence.toJson(0), "\"comparison\":\"not_comparable\"");
    }

    private static void verifyReceiverRegistration() {
        FirstTestEvidence registered = new FirstTestEvidence(0L, AudioReceiverRegistration.registered);
        String zeroArrivals = registered.toJson(1);
        contains(zeroArrivals, "\"bluetooth_receiver_registration\":\"registered\"");
        contains(zeroArrivals, "\"bluetooth_arrival_count\":0");
        contains(zeroArrivals, "\"bluetooth_arrivals\":[]");

        FirstTestEvidence failed = new FirstTestEvidence(0L, AudioReceiverRegistration.registration_failed);
        equal(null, failed.observeAudioBroadcast(widget(false, true), 0));
        String failedRegistration = failed.toJson(1);
        contains(failedRegistration, "\"bluetooth_receiver_registration\":\"registration_failed\"");
        contains(failedRegistration, "\"bluetooth_arrival_count\":0");
        contains(failedRegistration, "\"bluetooth_arrivals\":[]");
    }

    private static void verifyInterpretations() {
        FirstTestEvidence evidence = new FirstTestEvidence(0L, AudioReceiverRegistration.registered);
        Object[] unknownValues = { null, "true", Long.valueOf(1L), Integer.valueOf(2) };
        for (Object value : unknownValues) {
            equal(PlaybackInterpretation.unclassified,
                    evidence.observeAudioBroadcast(widget(false, value), 0));
        }
        Intent unreadableExtras = new Intent(MediaBluetoothVehicleDataSource.AUDIO_WIDGET_ACTION) {
            @Override public Bundle getExtras() { throw new IllegalStateException("PRIVATE"); }
        };
        equal(PlaybackInterpretation.unclassified,
                evidence.observeAudioBroadcast(unreadableExtras, 0));
        equal(PlaybackInterpretation.not_playing,
                evidence.observeAudioBroadcast(widget(null, false), 0));
        equal(6L, evidence.audioArrivalCount());
        equal(false, evidence.toJson(0).contains("PRIVATE"));
    }

    private static void verifyArrivalBounds() {
        FirstTestEvidence evidence = new FirstTestEvidence(0L, AudioReceiverRegistration.registered);
        Intent actionOnly = new Intent(MediaBluetoothVehicleDataSource.AUDIO_WIDGET_ACTION);
        long sessionMillis = FirstTestEvidence.SESSION_SECONDS * 1000L;
        equal(null, evidence.observeAudioBroadcast(null, 0));
        equal(null, evidence.observeAudioBroadcast(new Intent("other.action"), 0));
        equal(null, evidence.observeAudioBroadcast(actionOnly, -1));
        equal(null, evidence.observeAudioBroadcast(actionOnly, sessionMillis));
        equal(0L, evidence.audioArrivalCount());
        for (int index = 0; index <= FirstTestEvidence.MAX_ARRIVAL_DETAILS; index++) {
            evidence.observeAudioBroadcast(actionOnly, sessionMillis - 1);
        }
        int retained = FirstTestEvidence.MAX_ARRIVAL_DETAILS;
        equal((long) retained + 1, evidence.audioArrivalCount());
        String json = evidence.toJson(FirstTestEvidence.SESSION_SECONDS);
        contains(json, "\"bluetooth_arrival_count\":" + (retained + 1));
        contains(json, "\"sequence\":" + retained + ",\"elapsed_seconds\":299");
        equal(false, json.contains("\"sequence\":" + (retained + 1) + ","));
    }

    private static Intent widget(Object invisible, Object playingState) {
        Bundle extras = new Bundle();
        extras.put("invisible", invisible);
        extras.put("playing_state", playingState);
        extras.put("some_unknown_picture", new byte[] { 4, 9 });
        return new Intent(MediaBluetoothVehicleDataSource.AUDIO_WIDGET_ACTION).setExtras(extras);
    }

    private static void equal(Object expected, Object actual) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("First-test evidence differs from its expected projection");
        }
    }

    private static void contains(String text, String expected) {
        if (!text.contains(expected)) throw new AssertionError("Missing evidence field " + expected);
    }
}
