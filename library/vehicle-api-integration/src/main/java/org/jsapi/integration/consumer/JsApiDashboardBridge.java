package org.jsapi.integration.consumer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jsapi.core.SignalListener;
import org.jsapi.core.SignalReading;
import org.jsapi.core.Subscription;
import org.jsapi.integration.ipc.VehicleApiClient;

/**
 * Lifecycle adapter for Dashboard-style telemetry consumers.
 *
 * <p>The bridge forwards selected readings unchanged while a supported vehicle profile and
 * ignition are both active. The ignition reading is allowed through the gate so it can report
 * ignition-off transitions. Consumers provide profile support and may also set ignition from
 * their existing power service. Callbacks run on VehicleApi callback threads and are not
 * serialized; dispatch and serialize them as needed in the consumer. A callback already in flight
 * may complete after stop. On a bound-service
 * disconnect, stop this bridge and start it again after the client reconnects. This bridge only
 * closes subscriptions it created. The caller owns the VehicleApiClient lifecycle, starts it before
 * this bridge, and closes it after the bridge.</p>
 */
public final class JsApiDashboardBridge {
    /** Public MICOM ignition signal used to follow ignition transitions when subscribed. */
    public static final String IGNITION_SIGNAL_ID = "micom.ignition";

    private final VehicleApiClient client;
    private final List<String> signalIds;
    private final SignalListener listener;
    private final List<Subscription> subscriptions = new ArrayList<Subscription>();
    private boolean profileSupported;
    private boolean ignitionOn;
    private boolean started;
    private boolean closed;
    private long generation;

    /**
     * Creates a bridge for the selected signal IDs. Include the ignition signal when its Boolean
     * readings should update the gate; otherwise use setIgnitionOn from the consumer's power API.
     */
    public JsApiDashboardBridge(VehicleApiClient client, Collection<String> signalIds,
            SignalListener listener) {
        if (client == null) throw new IllegalArgumentException("client must not be null");
        if (signalIds == null || signalIds.isEmpty()) {
            throw new IllegalArgumentException("signalIds must not be empty");
        }
        if (listener == null) throw new IllegalArgumentException("listener must not be null");
        this.client = client;
        this.listener = listener;
        this.signalIds = new ArrayList<String>();
        Set<String> unique = new HashSet<String>();
        for (String signalId : signalIds) {
            if (signalId == null || signalId.trim().length() == 0) {
                throw new IllegalArgumentException("signalIds must not contain empty values");
            }
            if (!unique.add(signalId)) {
                throw new IllegalArgumentException("Duplicate signalId: " + signalId);
            }
            this.signalIds.add(signalId);
        }
    }

    /** Sets the consumer's exact-build/profile compatibility decision. */
    public synchronized void setProfileSupported(boolean supported) {
        profileSupported = supported;
        if (!supported) ignitionOn = false;
    }

    /**
     * Sets ignition state from the consumer's power service. If the MICOM ignition signal is
     * subscribed, its available Boolean callback also updates this state.
     */
    public synchronized void setIgnitionOn(boolean on) {
        ignitionOn = on;
    }

    /** Starts selected subscriptions. Repeated calls are ignored. */
    public synchronized void start() {
        if (closed) throw new IllegalStateException("Dashboard bridge is closed");
        if (started) return;
        if (!client.isConnected()) throw new IllegalStateException("Vehicle API client is not connected");

        started = true;
        final long activeGeneration = ++generation;
        List<Subscription> created = new ArrayList<Subscription>();
        try {
            for (String signalId : signalIds) {
                Subscription subscription = client.subscribe(signalId,
                        new BridgeListener(signalId, activeGeneration));
                if (subscription.isClosed()) {
                    throw new IllegalStateException("Could not subscribe to " + signalId);
                }
                created.add(subscription);
            }
            subscriptions.addAll(created);
        } catch (RuntimeException failure) {
            started = false;
            generation++;
            try { closeAll(created); }
            catch (RuntimeException cleanupFailure) { }
            throw failure;
        }
    }

    /** Stops this bridge's subscriptions without stopping or closing the shared API client. */
    public synchronized void stop() {
        if (!started) return;
        started = false;
        generation++;
        ignitionOn = false;
        List<Subscription> closing = new ArrayList<Subscription>(subscriptions);
        subscriptions.clear();
        closeAll(closing);
    }

    /** Stops this bridge. The shared client remains owned by the caller. */
    public synchronized void close() {
        if (closed) return;
        closed = true;
        stop();
    }

    private void onReading(String subscribedSignalId, long callbackGeneration,
            SignalReading<?> reading) {
        boolean isIgnition = IGNITION_SIGNAL_ID.equals(subscribedSignalId);
        boolean deliver;
        synchronized (this) {
            if (!started || generation != callbackGeneration) return;
            if (isIgnition) {
                ignitionOn = reading.isAvailable() && reading.getValue() instanceof Boolean
                        && ((Boolean) reading.getValue()).booleanValue();
            }
            deliver = isIgnition || (profileSupported && ignitionOn);
        }
        if (deliver && (isIgnition ? signalIds.contains(IGNITION_SIGNAL_ID) : true)) {
            listener.onSignal(reading);
        }
    }

    private static void closeAll(List<Subscription> closing) {
        RuntimeException firstFailure = null;
        for (Subscription subscription : closing) {
            try {
                subscription.close();
            } catch (RuntimeException failure) {
                if (firstFailure == null) firstFailure = failure;
            }
        }
        if (firstFailure != null) throw firstFailure;
    }

    private final class BridgeListener implements SignalListener {
        private final String subscribedSignalId;
        private final long callbackGeneration;
        BridgeListener(String subscribedSignalId, long callbackGeneration) {
            this.subscribedSignalId = subscribedSignalId;
            this.callbackGeneration = callbackGeneration;
        }
        public void onSignal(SignalReading<?> reading) {
            onReading(subscribedSignalId, callbackGeneration, reading);
        }
    }
}
