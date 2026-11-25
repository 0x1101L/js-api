package org.jsapi.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Shared signal routing and lifecycle for real and fake adapter registries. */
public abstract class AbstractVehicleAdapter implements VehicleAdapter {
    private final List<VehicleDataSource> sources = new ArrayList<VehicleDataSource>();
    private boolean starting;
    private boolean started;
    private boolean closed;
    private boolean sourcesClosed;

    protected final synchronized void registerSource(VehicleDataSource source) {
        if (source == null) throw new IllegalArgumentException("source must not be null");
        if (starting || started || closed) {
            throw new IllegalStateException("Sources must be registered before adapter start");
        }
        String sourceId = source.getSourceId();
        if (sourceId == null || sourceId.trim().length() == 0) {
            throw new IllegalArgumentException("sourceId must not be empty");
        }
        for (VehicleDataSource existing : sources) {
            if (sourceId.equals(existing.getSourceId())) {
                throw new IllegalArgumentException("Duplicate sourceId: " + sourceId);
            }
        }
        sources.add(source);
    }

    protected final synchronized VehicleDataSource findSourceById(String sourceId) {
        for (VehicleDataSource source : sources) {
            if (source.getSourceId().equals(sourceId)) return source;
        }
        return null;
    }

    private synchronized VehicleDataSource findSourceForSignal(String signalId) {
        for (VehicleDataSource source : sources) {
            Collection<String> supported = source.getSupportedSignalIds();
            if (supported != null && supported.contains(signalId)) return source;
        }
        return null;
    }

    private synchronized List<VehicleDataSource> sourceSnapshot() {
        return new ArrayList<VehicleDataSource>(sources);
    }

    public final Collection<String> getSourceIds() {
        Set<String> ids = new LinkedHashSet<String>();
        for (VehicleDataSource source : sourceSnapshot()) ids.add(source.getSourceId());
        return Collections.unmodifiableSet(ids);
    }

    public final Collection<String> getSignalIds() {
        Set<String> ids = new LinkedHashSet<String>();
        for (VehicleDataSource source : sourceSnapshot()) {
            Collection<String> supported = source.getSupportedSignalIds();
            if (supported != null) ids.addAll(supported);
        }
        return Collections.unmodifiableSet(ids);
    }

    public final SourceStatus getSourceStatus(String sourceId) {
        if (sourceId == null || sourceId.trim().length() == 0) {
            throw new IllegalArgumentException("sourceId must not be empty");
        }
        VehicleDataSource source = findSourceById(sourceId);
        if (source == null) {
            return new SourceStatus(sourceId, SourceStatus.State.UNAVAILABLE,
                    System.currentTimeMillis(), "SOURCE_NOT_REGISTERED", "No source is registered.");
        }
        SourceStatus status = source.getStatus();
        if (status == null) throw new IllegalStateException("Source returned null status: " + sourceId);
        return status;
    }

    public final SignalReading<?> readSignal(String signalId) {
        requireSignalId(signalId);
        VehicleDataSource source = findSourceForSignal(signalId);
        if (source == null) {
            return SignalReading.unavailable(signalId, "unregistered", System.currentTimeMillis(),
                    SignalState.UNSUPPORTED, "SIGNAL_NOT_REGISTERED", "No source supports this signal.");
        }
        synchronized (this) {
            if (closed) {
                return SignalReading.unavailable(signalId, source.getSourceId(), System.currentTimeMillis(),
                        SignalState.CLOSED, "ADAPTER_CLOSED", "Adapter is closed.");
            }
        }
        return source.readSignal(signalId);
    }

    public final Subscription subscribe(String signalId, SignalListener listener) {
        requireSignalId(signalId);
        if (listener == null) throw new IllegalArgumentException("listener must not be null");
        VehicleDataSource source = findSourceForSignal(signalId);
        if (source == null) return emptySubscription();
        synchronized (this) {
            if (closed) return emptySubscription();
        }
        return source.subscribe(signalId, listener);
    }

    public final void start() {
        final List<VehicleDataSource> snapshot;
        synchronized (this) {
            if (closed) throw new IllegalStateException("Adapter is closed");
            if (started || starting) return;
            starting = true;
            snapshot = new ArrayList<VehicleDataSource>(sources);
        }
        List<VehicleDataSource> successfullyStarted = new ArrayList<VehicleDataSource>();
        try {
            for (VehicleDataSource source : snapshot) {
                source.start();
                successfullyStarted.add(source);
            }
        } catch (RuntimeException failure) {
            closeSources(successfullyStarted);
            synchronized (this) {
                starting = false;
            }
            closeIfRequested();
            throw failure;
        }
        boolean closeNow;
        synchronized (this) {
            starting = false;
            closeNow = closed;
            if (!closeNow) started = true;
        }
        if (closeNow) closeRegisteredSources();
    }

    public final void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
            if (starting) return;
        }
        closeRegisteredSources();
    }

    private void closeIfRequested() {
        boolean closeNow;
        synchronized (this) { closeNow = closed; }
        if (closeNow) closeRegisteredSources();
    }

    private void closeRegisteredSources() {
        List<VehicleDataSource> snapshot;
        synchronized (this) {
            if (sourcesClosed) return;
            sourcesClosed = true;
            snapshot = new ArrayList<VehicleDataSource>(sources);
        }
        closeSources(snapshot);
    }

    private static void closeSources(List<VehicleDataSource> sources) {
        RuntimeException firstFailure = null;
        for (VehicleDataSource source : sources) {
            try {
                source.close();
            } catch (RuntimeException failure) {
                if (firstFailure == null) firstFailure = failure;
            }
        }
        if (firstFailure != null) throw firstFailure;
    }

    private static Subscription emptySubscription() {
        return new Subscription() {
            public void close() { }
            public boolean isClosed() { return true; }
        };
    }

    private static void requireSignalId(String signalId) {
        if (signalId == null || signalId.trim().length() == 0) {
            throw new IllegalArgumentException("signalId must not be empty");
        }
    }
}
