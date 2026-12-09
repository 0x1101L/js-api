package org.jsapi.core;

import java.util.Collection;

/** Backend contract shared by real and fake vehicle adapters. */
public interface VehicleAdapter {
    Collection<String> getSourceIds();
    Collection<String> getSignalIds();
    SourceStatus getSourceStatus(String sourceId);
    SignalReading<?> readSignal(String signalId);
    Subscription subscribe(String signalId, SignalListener listener);
    void start();
    void close();
}
