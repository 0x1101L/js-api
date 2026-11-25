package org.jsapi.core;

/** Availability of one signal value. This is separate from adapter health. */
public enum SignalState {
    AVAILABLE,
    NOT_RECEIVED,
    STALE,
    UNSUPPORTED,
    PERMISSION_DENIED,
    ERROR,
    CLOSED
}
