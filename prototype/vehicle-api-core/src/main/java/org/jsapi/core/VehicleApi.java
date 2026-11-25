package org.jsapi.core;

import java.util.Collection;

/** Stable consumer-facing API independent of real or simulated data sources. */
public interface VehicleApi {
    void start();
    SignalReading<?> readSignal(String signalId);
    SignalReading<?> getLatestSignal(String signalId);
    Collection<SourceStatus> getSourceStatuses();
    SourceStatus getSourceStatus(String sourceId);
    Subscription subscribe(String signalId, SignalListener listener);
    void close();
}
