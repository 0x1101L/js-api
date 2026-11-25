package org.jsapi.broadcast;

public final class BroadcastReadException extends Exception {
    public enum Reason { INVALID_CONTEXT, REGISTER_FAILED, UNREGISTER_FAILED }

    private final Reason reason;

    public BroadcastReadException(Reason reason, Throwable cause) {
        super(reason.name(), cause);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
