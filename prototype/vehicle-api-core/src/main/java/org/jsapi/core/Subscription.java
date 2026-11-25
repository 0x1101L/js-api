package org.jsapi.core;

/** Idempotent handle returned when observing signals. */
public interface Subscription {
    void close();
    boolean isClosed();
}
