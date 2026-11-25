package org.jsapi.integration;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jsapi.core.SignalListener;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;
import org.jsapi.core.Subscription;
import org.jsapi.core.VehicleDataSource;

/** Common callback fan-out and status helpers for the prototype-backed sources. */
abstract class BaseVehicleDataSource implements VehicleDataSource {
    private final String sourceId;
    private final List<String> signalIds;
    private final Map<String, List<SignalListener>> listeners =
            new LinkedHashMap<String, List<SignalListener>>();
    private volatile SourceStatus status;

    BaseVehicleDataSource(String sourceId, String[] signalIds) {
        if (sourceId == null || signalIds == null) throw new IllegalArgumentException();
        this.sourceId = sourceId;
        List<String> copy = new ArrayList<String>();
        for (String signalId : signalIds) {
            if (signalId == null || signalId.trim().length() == 0) {
                throw new IllegalArgumentException("signalId must not be empty");
            }
            copy.add(signalId);
        }
        this.signalIds = Collections.unmodifiableList(copy);
        status = new SourceStatus(sourceId, SourceStatus.State.INITIALIZING,
                System.currentTimeMillis(), null, null);
    }

    public final String getSourceId() { return sourceId; }
    public final Collection<String> getSupportedSignalIds() { return signalIds; }
    public final SourceStatus getStatus() { return status; }

    protected final void setStatus(SourceStatus.State state, String code, String detail) {
        status = new SourceStatus(sourceId, state, System.currentTimeMillis(), code, detail);
    }

    protected final void markReady(String detail) {
        setStatus(SourceStatus.State.READY, null, detail);
    }

    protected final SignalReading<Object> state(String signalId, SignalState state,
            String errorCode, String detail) {
        return SignalReading.unavailable(signalId, sourceId, System.currentTimeMillis(),
                state, errorCode, detail);
    }

    protected final boolean supports(String signalId) { return signalIds.contains(signalId); }

    public final Subscription subscribe(final String signalId, final SignalListener listener) {
        if (signalId == null || listener == null) throw new IllegalArgumentException();
        if (!supports(signalId)) return closedSubscription();
        synchronized (this) {
            List<SignalListener> values = listeners.get(signalId);
            if (values == null) {
                values = new ArrayList<SignalListener>();
                listeners.put(signalId, values);
            }
            values.add(listener);
        }
        return new Subscription() {
            private boolean closed;
            public void close() {
                synchronized (this) {
                    if (closed) return;
                    closed = true;
                }
                removeListener(signalId, listener);
            }
            public synchronized boolean isClosed() { return closed; }
        };
    }

    protected final void publish(SignalReading<?> reading) {
        if (reading == null) return;
        List<SignalListener> snapshot;
        synchronized (this) {
            List<SignalListener> registered = listeners.get(reading.getSignalId());
            snapshot = registered == null ? new ArrayList<SignalListener>()
                    : new ArrayList<SignalListener>(registered);
        }
        for (SignalListener listener : snapshot) {
            try { listener.onSignal(reading); }
            catch (RuntimeException ignored) { /* Preserve delivery to other listeners. */ }
        }
    }

    protected final SignalReading<?> unsupported(String signalId) {
        return state(signalId, SignalState.UNSUPPORTED, "SIGNAL_NOT_REGISTERED",
                "Signal is not registered by this source.");
    }

    protected final boolean isClosed(SourceStatus.State current) {
        return current == SourceStatus.State.CLOSED;
    }

    private synchronized void removeListener(String signalId, SignalListener listener) {
        List<SignalListener> values = listeners.get(signalId);
        if (values == null) return;
        values.remove(listener);
        if (values.isEmpty()) listeners.remove(signalId);
    }

    private static Subscription closedSubscription() {
        return new Subscription() {
            public void close() { }
            public boolean isClosed() { return true; }
        };
    }
}
