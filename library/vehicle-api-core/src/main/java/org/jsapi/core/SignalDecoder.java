package org.jsapi.core;

/**
 * Wraps source-decoded values and applies timestamp ordering before they enter
 * the shared store. Byte formats and unit conversions remain source-specific.
 */
public final class SignalDecoder {
    /**
     * Builds a sample after a domain decoder has applied its own validity
     * checks. Invalid received data keeps its raw value and unit, but is not
     * exposed as a current interpreted value.
     */
    public static <T> SignalReading<T> decodedSample(String signalId, T value,
            Object rawValue, String unit, String sourceId, long receivedAtMillis,
            boolean valid) {
        requireTimestamp(receivedAtMillis);
        if (valid) {
            return SignalReading.available(signalId, value, rawValue, unit,
                    sourceId, receivedAtMillis);
        }
        return SignalReading.state(signalId, null, rawValue, unit, sourceId,
                receivedAtMillis, SignalState.ERROR, "INVALID_SAMPLE",
                "The source decoder marked the received sample invalid.");
    }

    /** A signal with no sample remains distinct from a valid numeric zero. */
    public static SignalReading<Object> notReceived(String signalId,
            String sourceId, long checkedAtMillis) {
        requireTimestamp(checkedAtMillis);
        return SignalReading.unavailable(signalId, sourceId, checkedAtMillis,
                SignalState.NOT_RECEIVED, "NO_SAMPLE", "No sample has been received.");
    }

    /**
     * Selects the current reading or the new one. Only timestamps from the
     * same source are comparable; an older same-source update cannot replace
     * the current value. Equal timestamps remain admissible.
     */
    SignalReading<?> selectCurrent(SignalReading<?> candidate,
            SignalReading<?> current) {
        if (candidate == null) throw new IllegalArgumentException("reading must not be null");
        requireTimestamp(candidate.getReceivedAtMillis());
        if (current != null
                && current.getState() != SignalState.NOT_RECEIVED
                && candidate.getSourceId().equals(current.getSourceId())
                && candidate.getReceivedAtMillis() < current.getReceivedAtMillis()) {
            return current;
        }
        return candidate;
    }

    private static void requireTimestamp(long receivedAtMillis) {
        if (receivedAtMillis < 0) {
            throw new IllegalArgumentException("receivedAtMillis must not be negative");
        }
    }
}
