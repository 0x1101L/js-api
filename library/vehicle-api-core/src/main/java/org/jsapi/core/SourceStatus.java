package org.jsapi.core;

/** Health and access state of one registered vehicle data source. */
public final class SourceStatus {
    public enum State {
        INITIALIZING,
        READY,
        UNAVAILABLE,
        PERMISSION_DENIED,
        ERROR,
        CLOSED
    }

    private final String sourceId;
    private final State state;
    private final long changedAtMillis;
    private final String errorCode;
    private final String detail;

    public SourceStatus(String sourceId, State state, long changedAtMillis,
            String errorCode, String detail) {
        if (sourceId == null || sourceId.trim().length() == 0) {
            throw new IllegalArgumentException("sourceId must not be empty");
        }
        if (state == null) throw new IllegalArgumentException("state must not be null");
        this.sourceId = sourceId;
        this.state = state;
        this.changedAtMillis = changedAtMillis;
        this.errorCode = errorCode;
        this.detail = detail;
    }

    public static SourceStatus of(String sourceId, State state, long changedAtMillis) {
        return new SourceStatus(sourceId, state, changedAtMillis, null, null);
    }

    public String getSourceId() { return sourceId; }
    public State getState() { return state; }
    public long getChangedAtMillis() { return changedAtMillis; }
    public String getErrorCode() { return errorCode; }
    public String getDetail() { return detail; }
    public boolean isReady() { return state == State.READY; }
}
