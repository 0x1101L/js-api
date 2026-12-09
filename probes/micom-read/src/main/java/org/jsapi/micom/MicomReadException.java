package org.jsapi.micom;

public final class MicomReadException extends Exception {
    public enum Reason {
        INVALID_CONTEXT,
        SERVICE_UNAVAILABLE,
        CALL_FAILED,
        CLIENT_CLOSED
    }

    private final Reason reason;

    public MicomReadException(Reason reason, Throwable cause) {
        super(reason.name(), cause);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
