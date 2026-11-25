package org.jsapi.core;

/** Immutable signal sample carrying both decoded and source values. */
public final class SignalReading<T> {
    private final String signalId;
    private final T value;
    private final Object rawValue;
    private final String unit;
    private final String sourceId;
    private final long receivedAtMillis;
    private final SignalState state;
    private final String errorCode;
    private final String detail;

    private SignalReading(String signalId, T value, Object rawValue, String unit,
            String sourceId, long receivedAtMillis, SignalState state,
            String errorCode, String detail) {
        this.signalId = requireText(signalId, "signalId");
        this.value = value;
        this.rawValue = rawValue;
        this.unit = unit;
        this.sourceId = requireText(sourceId, "sourceId");
        this.receivedAtMillis = receivedAtMillis;
        if (state == null) throw new IllegalArgumentException("state must not be null");
        this.state = state;
        this.errorCode = errorCode;
        this.detail = detail;
    }

    public static <T> SignalReading<T> available(String signalId, T value,
            Object rawValue, String unit, String sourceId, long receivedAtMillis) {
        return new SignalReading<T>(signalId, value, rawValue, unit, sourceId,
                receivedAtMillis, SignalState.AVAILABLE, null, null);
    }

    public static <T> SignalReading<T> state(String signalId, T value,
            Object rawValue, String unit, String sourceId, long receivedAtMillis,
            SignalState state, String errorCode, String detail) {
        return new SignalReading<T>(signalId, value, rawValue, unit, sourceId,
                receivedAtMillis, state, errorCode, detail);
    }

    public static SignalReading<Object> unavailable(String signalId, String sourceId,
            long receivedAtMillis, SignalState state, String errorCode, String detail) {
        return state(signalId, null, null, null, sourceId, receivedAtMillis,
                state, errorCode, detail);
    }

    public String getSignalId() { return signalId; }
    public T getValue() { return value; }
    public Object getRawValue() { return rawValue; }
    public String getUnit() { return unit; }
    public String getSourceId() { return sourceId; }
    public long getReceivedAtMillis() { return receivedAtMillis; }
    public SignalState getState() { return state; }
    public String getErrorCode() { return errorCode; }
    public String getDetail() { return detail; }
    public boolean isAvailable() { return state == SignalState.AVAILABLE; }

    private static String requireText(String value, String name) {
        if (value == null || value.trim().length() == 0) {
            throw new IllegalArgumentException(name + " must not be empty");
        }
        return value;
    }
}
