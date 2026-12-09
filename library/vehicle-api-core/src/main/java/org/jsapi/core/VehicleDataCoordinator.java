package org.jsapi.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Consumer API that routes adapter data into a shared latest-value store. */
public final class VehicleDataCoordinator implements VehicleApi {
    private final VehicleAdapter adapter;
    private final SignalStateStore store;
    private final SignalDecoder decoder = new SignalDecoder();
    private final List<Subscription> upstream = new ArrayList<Subscription>();
    private boolean starting;
    private boolean started;
    private boolean closed;

    public VehicleDataCoordinator(VehicleAdapter adapter, SignalStateStore store) {
        if (adapter == null) throw new IllegalArgumentException("adapter must not be null");
        if (store == null) throw new IllegalArgumentException("store must not be null");
        this.adapter = adapter;
        this.store = store;
    }

    public void start() {
        final Collection<String> signalIds;
        synchronized (this) {
            if (closed) throw new IllegalStateException("Coordinator is closed");
            if (started || starting) return;
            starting = true;
            signalIds = new ArrayList<String>(adapter.getSignalIds());
        }
        final List<Subscription> pending = new ArrayList<Subscription>();
        try {
            for (String signalId : signalIds) {
                Subscription subscription = adapter.subscribe(signalId, new SignalListener() {
                    public void onSignal(SignalReading<?> reading) {
                        store.publishIfCurrent(reading, decoder);
                    }
                });
                if (subscription != null) pending.add(subscription);
            }
            adapter.start();
            for (String signalId : signalIds) {
                store.publishIfCurrent(adapter.readSignal(signalId), decoder);
            }
        } catch (RuntimeException failure) {
            closeSubscriptions(pending);
            synchronized (this) { starting = false; }
            if (isClosed()) adapter.close();
            throw failure;
        }
        boolean closeNow;
        synchronized (this) {
            starting = false;
            closeNow = closed;
            if (!closeNow) {
                upstream.addAll(pending);
                started = true;
            }
        }
        if (closeNow) {
            closeSubscriptions(pending);
            adapter.close();
        }
    }

    public SignalReading<?> readSignal(String signalId) {
        requireSignalId(signalId);
        synchronized (this) {
            if (closed) return SignalReading.unavailable(signalId, "coordinator",
                    System.currentTimeMillis(), SignalState.CLOSED, "COORDINATOR_CLOSED", "Coordinator is closed.");
        }
        SignalReading<?> reading = adapter.readSignal(signalId);
        return store.publishIfCurrent(reading, decoder);
    }

    public SignalReading<?> getLatestSignal(String signalId) {
        requireSignalId(signalId);
        SignalReading<?> reading = store.getLatest(signalId);
        return reading == null
                ? SignalDecoder.notReceived(signalId, "unknown", System.currentTimeMillis())
                : reading;
    }

    public Collection<SourceStatus> getSourceStatuses() {
        List<SourceStatus> statuses = new ArrayList<SourceStatus>();
        for (String sourceId : adapter.getSourceIds()) statuses.add(adapter.getSourceStatus(sourceId));
        return statuses;
    }

    public SourceStatus getSourceStatus(String sourceId) { return adapter.getSourceStatus(sourceId); }

    public Subscription subscribe(String signalId, SignalListener listener) {
        requireSignalId(signalId);
        return store.subscribe(signalId, listener);
    }

    public void close() {
        List<Subscription> snapshot;
        boolean closeAdapterNow;
        synchronized (this) {
            if (closed) return;
            closed = true;
            snapshot = new ArrayList<Subscription>(upstream);
            upstream.clear();
            closeAdapterNow = !starting;
        }
        closeSubscriptions(snapshot);
        if (closeAdapterNow) adapter.close();
    }

    private synchronized boolean isClosed() { return closed; }

    private static void closeSubscriptions(List<Subscription> subscriptions) {
        RuntimeException firstFailure = null;
        for (Subscription subscription : subscriptions) {
            try {
                subscription.close();
            } catch (RuntimeException failure) {
                if (firstFailure == null) firstFailure = failure;
            }
        }
        if (firstFailure != null) throw firstFailure;
    }

    private static void requireSignalId(String signalId) {
        if (signalId == null || signalId.trim().length() == 0) {
            throw new IllegalArgumentException("signalId must not be empty");
        }
    }
}
