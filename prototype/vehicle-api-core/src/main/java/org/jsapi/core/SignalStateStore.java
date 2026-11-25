package org.jsapi.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Thread-safe latest-value store; callbacks are always invoked outside its lock. */
public final class SignalStateStore {
    private final Map<String, SignalReading<?>> latest = new HashMap<String, SignalReading<?>>();
    private final Map<String, List<SignalListener>> listeners = new HashMap<String, List<SignalListener>>();
    private final SignalDecoder decoder = new SignalDecoder();

    public void publish(SignalReading<?> reading) {
        publishIfCurrent(reading, decoder);
    }

    SignalReading<?> publishIfCurrent(SignalReading<?> reading, SignalDecoder signalDecoder) {
        if (reading == null) throw new IllegalArgumentException("reading must not be null");
        if (signalDecoder == null) throw new IllegalArgumentException("signalDecoder must not be null");
        List<SignalListener> snapshot;
        synchronized (this) {
            SignalReading<?> current = latest.get(reading.getSignalId());
            SignalReading<?> selected = signalDecoder.selectCurrent(reading, current);
            if (selected == current) return current;
            latest.put(reading.getSignalId(), selected);
            List<SignalListener> registered = listeners.get(reading.getSignalId());
            snapshot = registered == null ? new ArrayList<SignalListener>()
                    : new ArrayList<SignalListener>(registered);
        }
        for (SignalListener listener : snapshot) listener.onSignal(reading);
        return reading;
    }

    public synchronized SignalReading<?> getLatest(String signalId) {
        return latest.get(requireSignalId(signalId));
    }

    public Subscription subscribe(String signalId, SignalListener listener) {
        final String key = requireSignalId(signalId);
        if (listener == null) throw new IllegalArgumentException("listener must not be null");
        synchronized (this) {
            List<SignalListener> registered = listeners.get(key);
            if (registered == null) {
                registered = new ArrayList<SignalListener>();
                listeners.put(key, registered);
            }
            registered.add(listener);
        }
        return new StoreSubscription(this, key, listener);
    }

    private synchronized void remove(String signalId, SignalListener listener) {
        List<SignalListener> registered = listeners.get(signalId);
        if (registered == null) return;
        registered.remove(listener);
        if (registered.isEmpty()) listeners.remove(signalId);
    }

    private static String requireSignalId(String signalId) {
        if (signalId == null || signalId.trim().length() == 0) {
            throw new IllegalArgumentException("signalId must not be empty");
        }
        return signalId;
    }

    private static final class StoreSubscription implements Subscription {
        private final SignalStateStore store;
        private final String signalId;
        private final SignalListener listener;
        private boolean closed;

        StoreSubscription(SignalStateStore store, String signalId, SignalListener listener) {
            this.store = store;
            this.signalId = signalId;
            this.listener = listener;
        }

        public void close() {
            synchronized (this) {
                if (closed) return;
                closed = true;
            }
            store.remove(signalId, listener);
        }

        public synchronized boolean isClosed() { return closed; }
    }
}
