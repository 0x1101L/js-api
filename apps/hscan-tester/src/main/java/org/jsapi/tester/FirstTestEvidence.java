package org.jsapi.tester;

import android.content.Intent;
import android.os.Bundle;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;
import org.jsapi.integration.MediaBluetoothVehicleDataSource;

/** Evidence retained after comparison. Numeric readings and media payloads stay outside this model. */
final class FirstTestEvidence {
    static final String ODOMETER_SIGNAL = "hscan.odometer";
    static final String ODOMETER_SOURCE = "hscan-read";
    static final String ODOMETER_UNIT = "km (app label; vehicle unit unverified)";
    static final int SESSION_SECONDS = 300;
    static final int MAX_ARRIVAL_DETAILS = 120;

    enum Comparison { match, mismatch, not_comparable }
    enum AudioReceiverRegistration { registered, registration_failed }
    enum PlaybackInterpretation { playing, not_playing, widget_hidden, unclassified }

    private final String startedAtUtcMinute;
    private final AudioReceiverRegistration audioReceiverRegistration;
    private final List<AudioArrival> audioArrivals = new ArrayList<AudioArrival>();
    private long audioArrivalCount;
    private Comparison comparison = Comparison.not_comparable;
    private SourceStatus.State sourceState;
    private String accessState = "NOT_REQUESTED";
    private boolean floatValue;
    private boolean labeledKm;
    private boolean comparable;

    FirstTestEvidence(long startedAtMillis, AudioReceiverRegistration audioReceiverRegistration) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        startedAtUtcMinute = format.format(new Date(startedAtMillis));
        this.audioReceiverRegistration = audioReceiverRegistration;
    }

    /** Returns the reading only for display. The evidence retains its reviewed labels. */
    Float observeOdometer(SignalReading<?> reading, SourceStatus.State status) {
        comparison = Comparison.not_comparable;
        sourceState = status;
        accessState = reading == null ? SignalState.ERROR.name() : reading.getState().name();
        Object value = reading == null ? null : reading.getValue();
        floatValue = value instanceof Float;
        labeledKm = reading != null && ODOMETER_UNIT.equals(reading.getUnit());
        comparable = false;
        if (!floatValue || !labeledKm || !reading.isAvailable()
                || !ODOMETER_SIGNAL.equals(reading.getSignalId())
                || !ODOMETER_SOURCE.equals(reading.getSourceId())) return null;
        Float display = (Float) value;
        comparable = !display.isNaN() && !display.isInfinite() && display.floatValue() >= 0f;
        return comparable ? display : null;
    }

    void compare(Comparison result) {
        if (comparable || result == Comparison.not_comparable) comparison = result;
    }

    // Historical sender evidence establishes a widget action and partial updates.
    // The playing_state interpretation comes from the Dashboard consumer.
    private static PlaybackInterpretation interpretPlayback(Object invisible, Object playingState) {
        if (Boolean.TRUE.equals(invisible)) return PlaybackInterpretation.widget_hidden;
        if (Boolean.TRUE.equals(playingState) || Integer.valueOf(1).equals(playingState)) {
            return PlaybackInterpretation.playing;
        }
        if (Boolean.FALSE.equals(playingState) || Integer.valueOf(0).equals(playingState)) {
            return PlaybackInterpretation.not_playing;
        }
        return PlaybackInterpretation.unclassified;
    }

    PlaybackInterpretation observeAudioBroadcast(Intent intent, long elapsedMillis) {
        if (audioReceiverRegistration != AudioReceiverRegistration.registered
                || elapsedMillis < 0 || elapsedMillis >= SESSION_SECONDS * 1000L || intent == null
                || !MediaBluetoothVehicleDataSource.AUDIO_WIDGET_ACTION.equals(intent.getAction())) {
            return null;
        }
        audioArrivalCount++;
        PlaybackInterpretation interpretation = PlaybackInterpretation.unclassified;
        try {
            Bundle extras = intent.getExtras();
            if (extras != null) {
                interpretation = interpretPlayback(extras.get("invisible"), extras.get("playing_state"));
            }
        } catch (RuntimeException malformed) {
            // The action arrived. Unreadable extras leave its playback unclassified.
        }
        if (audioArrivals.size() < MAX_ARRIVAL_DETAILS) {
            audioArrivals.add(new AudioArrival((int) (elapsedMillis / 1000L), interpretation));
        }
        return interpretation;
    }

    long audioArrivalCount() { return audioArrivalCount; }

    String toJson(int durationSeconds) {
        // Only fixed literals, enum names and session-relative timing reach this serializer.
        StringBuilder out = new StringBuilder(1024);
        out.append("{\n  \"format\":\"js-api-first-test-evidence-v2\",\n")
                .append("  \"session_started_at_utc_minute\":\"")
                .append(startedAtUtcMinute).append("\",\n")
                .append("  \"duration_seconds\":").append(durationSeconds).append(",\n")
                .append("  \"bluetooth_sender\":\"unauthenticated\",\n")
                .append("  \"bluetooth_receiver_registration\":\"")
                .append(audioReceiverRegistration).append("\",\n")
                .append("  \"odometer\":{\"comparison\":\"").append(comparison)
                .append("\",\"source_id\":\"").append(ODOMETER_SOURCE)
                .append("\",\"access_state\":\"").append(accessState).append('"');
        if (sourceState != null) {
            out.append(",\"source_state\":\"").append(sourceState).append('"');
        }
        if (floatValue) out.append(",\"value_type\":\"Float\"");
        if (labeledKm) out.append(",\"unit\":\"").append(ODOMETER_UNIT).append('"');
        out.append("},\n  \"bluetooth_arrival_count\":").append(audioArrivalCount)
                .append(",\n  \"bluetooth_arrivals\":[");
        for (int index = 0; index < audioArrivals.size(); index++) {
            if (index > 0) out.append(',');
            AudioArrival event = audioArrivals.get(index);
            out.append("\n    {\"sequence\":").append(index + 1)
                    .append(",\"elapsed_seconds\":").append(event.elapsedSeconds)
                    .append(",\"playback_interpretation\":\"")
                    .append(event.interpretation).append("\"}");
        }
        if (!audioArrivals.isEmpty()) out.append('\n').append("  ");
        return out.append("]\n}\n").toString();
    }

    private static final class AudioArrival {
        final int elapsedSeconds;
        final PlaybackInterpretation interpretation;

        AudioArrival(int elapsedSeconds, PlaybackInterpretation interpretation) {
            this.elapsedSeconds = elapsedSeconds;
            this.interpretation = interpretation;
        }
    }
}
