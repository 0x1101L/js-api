package org.jsapi.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Deterministic scenario and pre-decoded dump backend for host, AVD, and UI work. */
public final class FakeVehicleAdapter extends AbstractVehicleAdapter implements VehicleControlApi {
    private final Map<String, FakeSource> fakeSources = new HashMap<String, FakeSource>();
    private final Map<String, CommandResult> commandOutcomes = new HashMap<String, CommandResult>();
    private final List<CommandRequest> commandHistory = new ArrayList<CommandRequest>();

    /** Configures a request-specific denial for deterministic Fake-only checks. */
    public synchronized FakeVehicleAdapter denyCommand(String commandId, String code, String message) {
        requireCommandId(commandId);
        commandOutcomes.put(commandId, CommandResult.denied(commandId, code, message));
        return this;
    }

    /** Configures a request-specific failure for deterministic Fake-only checks. */
    public synchronized FakeVehicleAdapter failCommand(String commandId, String code, String message) {
        requireCommandId(commandId);
        commandOutcomes.put(commandId, CommandResult.failed(commandId, code, message));
        return this;
    }

    /** Records and simulates requests. This adapter has no vehicle command transport. */
    public synchronized CommandResult request(CommandRequest request) {
        if (request == null) throw new IllegalArgumentException("request must not be null");
        if (!request.hasExplicitOptIn()) {
            return CommandResult.denied(request.getCommandId(), "OPT_IN_REQUIRED",
                    "Explicit opt-in is required before requesting a command.");
        }
        commandHistory.add(request);
        if (request.isDryRun()) return CommandResult.dryRun(request.getCommandId());
        CommandResult configured = commandOutcomes.get(request.getCommandId());
        return configured == null ? CommandResult.simulated(request.getCommandId()) : configured;
    }

    public synchronized Collection<CommandRequest> getCommandHistory() {
        return Collections.unmodifiableList(new ArrayList<CommandRequest>(commandHistory));
    }

    public synchronized FakeVehicleAdapter addSource(String sourceId, Collection<String> signalIds) {
        if (sourceId == null || sourceId.trim().length() == 0) {
            throw new IllegalArgumentException("sourceId must not be empty");
        }
        if (fakeSources.containsKey(sourceId)) throw new IllegalArgumentException("Duplicate sourceId: " + sourceId);
        FakeSource source = new FakeSource(sourceId, signalIds);
        registerSource(source);
        fakeSources.put(sourceId, source);
        return this;
    }

    public void setSourceStatus(SourceStatus status) {
        if (status == null) throw new IllegalArgumentException("status must not be null");
        FakeSource source = requireFakeSource(status.getSourceId());
        source.setStatus(status);
    }

    public void publish(SignalReading<?> reading) {
        if (reading == null) throw new IllegalArgumentException("reading must not be null");
        FakeSource source = requireFakeSource(reading.getSourceId());
        source.publish(reading);
    }

    /** Applies scenario events in insertion order without adding timing or vehicle behavior. */
    public void replay(Scenario scenario) {
        if (scenario == null) throw new IllegalArgumentException("scenario must not be null");
        for (Scenario.Event event : scenario.snapshot()) {
            if (event.status != null) setSourceStatus(event.status);
            else publish(event.reading);
        }
    }

    /** Replays already-decoded dump records in the order supplied by the caller. */
    public void replayDump(Collection<? extends SignalReading<?>> readings) {
        if (readings == null) throw new IllegalArgumentException("readings must not be null");
        for (SignalReading<?> reading : readings) publish(reading);
    }

    private synchronized FakeSource requireFakeSource(String sourceId) {
        FakeSource source = fakeSources.get(sourceId);
        if (source == null) throw new IllegalArgumentException("No fake source registered: " + sourceId);
        return source;
    }

    private static void requireCommandId(String commandId) {
        if (commandId == null || commandId.trim().length() == 0) {
            throw new IllegalArgumentException("commandId must not be empty");
        }
    }

    public static final class Scenario {
        private final List<Event> events = new ArrayList<Event>();

        public synchronized Scenario sourceStatus(SourceStatus status) {
            if (status == null) throw new IllegalArgumentException("status must not be null");
            events.add(new Event(status, null));
            return this;
        }

        public synchronized Scenario reading(SignalReading<?> reading) {
            if (reading == null) throw new IllegalArgumentException("reading must not be null");
            events.add(new Event(null, reading));
            return this;
        }

        private synchronized List<Event> snapshot() { return new ArrayList<Event>(events); }

        private static final class Event {
            final SourceStatus status;
            final SignalReading<?> reading;
            Event(SourceStatus status, SignalReading<?> reading) {
                this.status = status;
                this.reading = reading;
            }
        }
    }

    private static final class FakeSource implements VehicleDataSource {
        private final String sourceId;
        private final List<String> signalIds;
        private final Map<String, SignalReading<?>> latest = new HashMap<String, SignalReading<?>>();
        private final Map<String, List<SignalListener>> listeners = new HashMap<String, List<SignalListener>>();
        private SourceStatus status;
        private boolean closed;

        FakeSource(String sourceId, Collection<String> signalIds) {
            if (signalIds == null || signalIds.isEmpty()) {
                throw new IllegalArgumentException("signalIds must not be empty");
            }
            this.sourceId = sourceId;
            this.signalIds = new ArrayList<String>();
            for (String signalId : signalIds) {
                if (signalId == null || signalId.trim().length() == 0) {
                    throw new IllegalArgumentException("signalIds must not contain empty values");
                }
                if (this.signalIds.contains(signalId)) throw new IllegalArgumentException("Duplicate signalId: " + signalId);
                this.signalIds.add(signalId);
            }
            this.status = SourceStatus.of(sourceId, SourceStatus.State.INITIALIZING,
                    System.currentTimeMillis());
        }

        public String getSourceId() { return sourceId; }
        public synchronized Collection<String> getSupportedSignalIds() {
            return Collections.unmodifiableList(new ArrayList<String>(signalIds));
        }
        public synchronized SourceStatus getStatus() { return status; }

        public synchronized SignalReading<?> readSignal(String signalId) {
            requireSupported(signalId);
            SignalReading<?> reading = latest.get(signalId);
            return reading == null
                    ? SignalReading.unavailable(signalId, sourceId, System.currentTimeMillis(),
                            SignalState.NOT_RECEIVED, "NO_SAMPLE", "No sample has been replayed.")
                    : reading;
        }

        public Subscription subscribe(String signalId, SignalListener listener) {
            requireSupported(signalId);
            if (listener == null) throw new IllegalArgumentException("listener must not be null");
            synchronized (this) {
                if (closed) return closedSubscription();
                List<SignalListener> registered = listeners.get(signalId);
                if (registered == null) {
                    registered = new ArrayList<SignalListener>();
                    listeners.put(signalId, registered);
                }
                registered.add(listener);
            }
            return new FakeSubscription(this, signalId, listener);
        }

        public synchronized void start() {
            if (closed) throw new IllegalStateException("Fake source is closed");
            if (status.getState() == SourceStatus.State.INITIALIZING) {
                status = SourceStatus.of(sourceId, SourceStatus.State.READY, System.currentTimeMillis());
            }
        }

        public synchronized void close() {
            if (closed) return;
            closed = true;
            status = SourceStatus.of(sourceId, SourceStatus.State.CLOSED, System.currentTimeMillis());
            listeners.clear();
        }

        synchronized void setStatus(SourceStatus status) {
            if (!sourceId.equals(status.getSourceId())) throw new IllegalArgumentException("Wrong sourceId");
            this.status = status;
        }

        void publish(SignalReading<?> reading) {
            List<SignalListener> snapshot;
            synchronized (this) {
                requireSupported(reading.getSignalId());
                if (!sourceId.equals(reading.getSourceId())) throw new IllegalArgumentException("Wrong sourceId");
                if (closed) return;
                latest.put(reading.getSignalId(), reading);
                List<SignalListener> registered = listeners.get(reading.getSignalId());
                snapshot = registered == null ? new ArrayList<SignalListener>()
                        : new ArrayList<SignalListener>(registered);
            }
            for (SignalListener listener : snapshot) listener.onSignal(reading);
        }

        private void remove(String signalId, SignalListener listener) {
            synchronized (this) {
                List<SignalListener> registered = listeners.get(signalId);
                if (registered == null) return;
                registered.remove(listener);
                if (registered.isEmpty()) listeners.remove(signalId);
            }
        }

        private void requireSupported(String signalId) {
            if (!signalIds.contains(signalId)) throw new IllegalArgumentException("Unsupported signal: " + signalId);
        }

        private static Subscription closedSubscription() {
            return new Subscription() {
                public void close() { }
                public boolean isClosed() { return true; }
            };
        }
    }

    private static final class FakeSubscription implements Subscription {
        private final FakeSource source;
        private final String signalId;
        private final SignalListener listener;
        private boolean closed;
        FakeSubscription(FakeSource source, String signalId, SignalListener listener) {
            this.source = source;
            this.signalId = signalId;
            this.listener = listener;
        }
        public void close() {
            synchronized (this) {
                if (closed) return;
                closed = true;
            }
            source.remove(signalId, listener);
        }
        public synchronized boolean isClosed() { return closed; }
    }
}
