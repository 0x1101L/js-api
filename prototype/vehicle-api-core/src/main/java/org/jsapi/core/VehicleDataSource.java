package org.jsapi.core;

import java.util.Collection;

/** A domain adapter such as HSCAN, MICOM, DATC, BCM, or a provider. */
public interface VehicleDataSource {
    String getSourceId();
    Collection<String> getSupportedSignalIds();
    SourceStatus getStatus();
    SignalReading<?> readSignal(String signalId);
    Subscription subscribe(String signalId, SignalListener listener);
    void start();
    void close();
}
