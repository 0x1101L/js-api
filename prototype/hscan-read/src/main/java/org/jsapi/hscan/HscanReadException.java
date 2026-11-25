package org.jsapi.hscan;

public final class HscanReadException extends Exception {
    public enum Reason {
        INVALID_CONTEXT,
        CLIENT_CLOSED,
        LIBRARY_UNAVAILABLE,
        SERVICE_UNAVAILABLE,
        API_MISMATCH,
        CALL_FAILED
    }

    private final Reason reason;

    public HscanReadException(Reason reason, Throwable cause) {
        super(reason.name(), cause);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
