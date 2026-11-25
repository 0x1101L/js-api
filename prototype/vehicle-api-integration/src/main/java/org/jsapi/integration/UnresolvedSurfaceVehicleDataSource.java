package org.jsapi.integration;

import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;

/** Registers statically identified signals without guessing an unverified OEM call path. */
abstract class UnresolvedSurfaceVehicleDataSource extends BaseVehicleDataSource {
    private final String unavailableCode;
    private final String detail;

    UnresolvedSurfaceVehicleDataSource(String sourceId, String[] signalIds,
            String unavailableCode, String detail) {
        super(sourceId, signalIds);
        this.unavailableCode = unavailableCode;
        this.detail = detail;
    }

    public synchronized void start() {
        if (getStatus().getState() == SourceStatus.State.CLOSED) return;
        setStatus(SourceStatus.State.UNAVAILABLE, unavailableCode, detail);
    }

    public SignalReading<?> readSignal(String signalId) {
        if (!supports(signalId)) return unsupported(signalId);
        if (getStatus().getState() == SourceStatus.State.CLOSED) {
            return state(signalId, SignalState.CLOSED, "SOURCE_CLOSED",
                    "The unresolved domain source is closed.");
        }
        return state(signalId, SignalState.NOT_RECEIVED, unavailableCode, detail);
    }

    public synchronized void close() {
        if (getStatus().getState() != SourceStatus.State.CLOSED) {
            setStatus(SourceStatus.State.CLOSED, null, null);
        }
    }
}
