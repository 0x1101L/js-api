package org.jsapi.plugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.Subscription;

/** Transport-independent session. Timestamps and Clock use the same millisecond time base. */
public final class VehicleSession implements java.io.Closeable {
    public enum Mode { NORMAL, LIMITED }
    public interface Clock { long nowMillis(); }
    public interface Lifecycle { void start(); void close(); }
    public interface SettingsLifecycle extends Lifecycle { void onSettingsChanged(); }
    /** A lifecycle whose vehicle calls may still be running when close() returns. */
    public interface TerminableLifecycle extends Lifecycle { boolean isTerminated(); }
    public interface StatusListener { void onStatus(Status status); }
    public interface SignalListener { void onSignal(SignalReading<?> reading); }
    public interface RawListener { void onRaw(RawSnapshot snapshot); }

    public static final class Status {
        private final Mode mode;
        private final String reason;
        private Status(Mode mode, String reason) { this.mode = mode; this.reason = reason; }
        public Mode getMode() { return mode; }
        public String getReason() { return reason; }
    }
    public static final class Settings {
        public enum TransmissionType { AUTO, DCT, MANUAL }
        private final long timeoutMillis;
        private final boolean rawEnabled;
        private final boolean profileTimeouts;
        private final Map<String, String> units;
        private final boolean dctTemperatureEnabled;
        private final TransmissionType transmissionType;
        public Settings(long timeoutMillis, boolean rawEnabled) { this(timeoutMillis, rawEnabled, false, Collections.<String, String>emptyMap(), false, TransmissionType.AUTO); }
        private Settings(long timeoutMillis, boolean rawEnabled, boolean profileTimeouts, Map<String, String> units, boolean dctTemperatureEnabled, TransmissionType transmissionType) {
            if (timeoutMillis <= 0) throw new IllegalArgumentException("timeoutMillis must be positive");
            this.timeoutMillis = timeoutMillis;
            this.rawEnabled = rawEnabled; this.profileTimeouts = profileTimeouts;
            this.units = Collections.unmodifiableMap(new HashMap<String, String>(units));
            this.dctTemperatureEnabled = dctTemperatureEnabled;
            this.transmissionType = transmissionType;
        }
        public static Settings profileDefaults(boolean rawEnabled) { return new Settings(60000, rawEnabled, true, Collections.<String, String>emptyMap(), false, TransmissionType.AUTO); }
        public Settings withUnit(String baseUnit, String displayUnit) {
            if (baseUnit == null || displayUnit == null) throw new IllegalArgumentException("units required");
            Units.convert(1.0, baseUnit, displayUnit);
            Map<String, String> copy = new HashMap<String, String>(units); copy.put(baseUnit, displayUnit);
            return new Settings(timeoutMillis, rawEnabled, profileTimeouts, copy, dctTemperatureEnabled, transmissionType);
        }
        public Settings withDctTemperatureEnabled(boolean enabled) { return new Settings(timeoutMillis, rawEnabled, profileTimeouts, units, enabled, transmissionType); }
        public Settings withTransmissionType(TransmissionType type) {
            if (type == null) throw new IllegalArgumentException("transmission type required");
            return new Settings(timeoutMillis, rawEnabled, profileTimeouts, units, dctTemperatureEnabled, type);
        }
        public boolean isDctTemperatureEnabled() { return dctTemperatureEnabled; }
        public TransmissionType getTransmissionType() { return transmissionType; }
        public String getDisplayUnit(String baseUnit) { return units.get(baseUnit); }
        public long getTimeoutMillis() { return timeoutMillis; }
        public boolean isRawEnabled() { return rawEnabled; }
    }
    public static final class RawSnapshot {
        private final String source;
        private final String kind;
        private final byte[] payload;
        private final long timestamp;
        private RawSnapshot(String source, String kind, byte[] payload, long timestamp) {
            this.source = source; this.kind = kind; this.payload = payload.clone(); this.timestamp = timestamp;
        }
        public String getSource() { return source; }
        public String getKind() { return kind; }
        public byte[] getPayload() { return payload.clone(); }
        public long getTimestampMillis() { return timestamp; }
    }
    private static final class RawKey {
        final String source, kind;
        RawKey(String source, String kind) { this.source = source; this.kind = kind; }
        public boolean equals(Object o) {
            if (!(o instanceof RawKey)) return false;
            RawKey k = (RawKey) o; return source.equals(k.source) && kind.equals(k.kind);
        }
        public int hashCode() { return 31 * source.hashCode() + kind.hashCode(); }
    }
    private final class Handle implements Subscription {
        private boolean closed;
        private final List<?> list;
        private final Object listener;
        Handle(List<?> list, Object listener) { this.list = list; this.listener = listener; }
        public void close() { synchronized (VehicleSession.this) { if (!closed) { list.remove(listener); closed = true; } } }
        public boolean isClosed() { synchronized (VehicleSession.this) { return closed || VehicleSession.this.closed; } }
    }
    private final VehicleType vehicleType;
    private volatile Settings settings;
    private final Clock clock;
    private final ThreadPoolExecutor delivery;
    private Status status = new Status(Mode.LIMITED, "profile not verified");
    private boolean closed;
    private boolean closeFinished;
    private Lifecycle lifecycle;
    private final Map<String, Map<String, SignalReading<?>>> readings = new HashMap<String, Map<String, SignalReading<?>>>();
    private final Map<String, SignalReading<?>> lastValid = new HashMap<String, SignalReading<?>>();
    private Set<String> supportedSignals;
    private final Map<String, SignalReading<?>> delivered = new HashMap<String, SignalReading<?>>();
    private final Map<String, Boolean> specific = new HashMap<String, Boolean>();
    private final Map<RawKey, RawSnapshot> raw = new LinkedHashMap<RawKey, RawSnapshot>();
    private final List<StatusListener> statusListeners = new ArrayList<StatusListener>();
    private final Map<String, List<SignalListener>> signalListeners = new HashMap<String, List<SignalListener>>();
    private final List<RawListener> rawListeners = new ArrayList<RawListener>();

    public VehicleSession(VehicleType type, boolean rawEnabled, long timeoutMillis, Clock clock) {
        this(type, new Settings(timeoutMillis, rawEnabled), clock);
    }
    public VehicleSession(VehicleType type, Settings settings, Clock clock) {
        this(type, settings, clock, false);
    }

    /** Android sessions deliver callbacks on one worker with a bounded queue. */
    public VehicleSession(VehicleType type, Settings settings, Clock clock, boolean asyncDelivery) {
        if (type == null || settings == null || clock == null) {
            throw new IllegalArgumentException("type, settings and clock are required");
        }
        this.vehicleType = type;
        this.settings = settings;
        this.clock = clock;
        delivery = asyncDelivery ? new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<Runnable>(128), new ThreadFactory() {
                    public Thread newThread(Runnable task) {
                        Thread thread = new Thread(task, "jsapi-callbacks");
                        thread.setDaemon(true);
                        return thread;
                    }
                }, new ThreadPoolExecutor.DiscardOldestPolicy()) : null;
    }
    /** Attach exactly once and start the transport before returning the session to a caller. */
    public void attachLifecycle(Lifecycle value) {
        if (value == null) throw new IllegalArgumentException("lifecycle required");
        synchronized (this) { requireOpen(); if (lifecycle != null) throw new IllegalStateException("lifecycle already attached"); lifecycle = value; }
        try { value.start(); } catch (RuntimeException e) { close(); throw e; } catch (Error e) { close(); throw e; }
    }
    public boolean isRawEnabled() { return settings.isRawEnabled(); }
    /** Replaces immutable settings; owners must reconcile their transport after this call. */
    public void updateSettings(Settings value) {
        List<String> ids; Lifecycle owner;
        synchronized (this) { requireOpen(); if (value == null) throw new IllegalArgumentException("settings required"); settings = value; if (!value.isRawEnabled()) raw.clear(); ids = new ArrayList<String>(signalListeners.keySet()); owner = lifecycle; }
        if (owner instanceof SettingsLifecycle) ((SettingsLifecycle) owner).onSettingsChanged();
        for (String id : ids) notifySignal(id);
    }
    /** An explicitly supplied catalog distinguishes unsupported IDs from supported IDs awaiting data. */
    public synchronized void setSupportedSignals(Set<String> ids) {
        requireOpen(); if (ids == null || ids.contains(null)) throw new IllegalArgumentException("supported ids required"); supportedSignals = new HashSet<String>(ids);
    }
    /** Returns a defensive immutable copy; an empty set also represents an unset catalog. */
    public synchronized Set<String> getSupportedSignals() {
        requireOpen(); return supportedSignals == null ? Collections.<String>emptySet() : Collections.unmodifiableSet(new HashSet<String>(supportedSignals));
    }
    public VehicleType getVehicleType() { return vehicleType; }
    public Settings getSettings() { return settings; }
    public synchronized Status getStatus() { return status; }
    public void setStatus(Mode mode, String reason) {
        List<String> invalidated = new ArrayList<String>();
        Runnable notification;
        synchronized (this) {
            requireOpen();
            if (mode == null || (mode == Mode.LIMITED && (reason == null || reason.trim().length() == 0))) {
                throw new IllegalArgumentException("limited mode requires a reason");
            }
            final Status next = new Status(mode, reason);
            status = next;
            if (mode == Mode.LIMITED) {
                for (Map.Entry<String, Boolean> entry : specific.entrySet()) {
                    if (Boolean.TRUE.equals(entry.getValue())) {
                        String id = entry.getKey();
                        readings.remove(id);
                        lastValid.remove(id);
                        invalidated.add(id);
                    }
                }
            }
            final List<StatusListener> listeners = new ArrayList<StatusListener>(statusListeners);
            notification = listeners.isEmpty() ? null : defer(new Runnable() {
                public void run() {
                    for (StatusListener listener : listeners) {
                        if (subscribed(statusListeners, listener)) sendStatus(listener, next);
                    }
                }
            });
        }
        runInline(notification);
        for (String id : invalidated) notifySignal(id);
    }

    public Subscription subscribeStatus(final StatusListener listener) {
        final Handle handle;
        Runnable notification;
        synchronized (this) {
            requireOpen();
            if (listener == null) throw new IllegalArgumentException("listener required");
            statusListeners.add(listener);
            handle = new Handle(statusListeners, listener);
            final Status initial = status;
            notification = defer(new Runnable() {
                public void run() { if (!handle.isClosed()) sendStatus(listener, initial); }
            });
        }
        runInline(notification);
        return handle;
    }

    private static void sendStatus(StatusListener listener, Status update) {
        try { listener.onStatus(update); } catch (RuntimeException ignored) { }
    }

    /** Accept only immutable scalar decoded and raw values; invalid states expose no value. */
    public boolean acceptSignal(SignalReading<?> input, boolean vehicleSpecific) {
        String id;
        synchronized (this) {
            requireOpen();
            if (input == null) throw new IllegalArgumentException("reading required");
            if (vehicleSpecific && status.getMode() == Mode.LIMITED) return false;
            checkScalar(input.getValue());
            checkScalar(input.getRawValue());
            id = input.getSignalId();
            Boolean known = specific.get(id);
            if (known != null && known.booleanValue() != vehicleSpecific) {
                throw new IllegalArgumentException("signal classification changed");
            }
            specific.put(id, Boolean.valueOf(vehicleSpecific));
            SignalState state = input.isAvailable() && input.getValue() == null
                    ? SignalState.ERROR : input.getState();
            SignalReading<?> clean = SignalReading.state(id, input.isAvailable() ? input.getValue() : null,
                    input.getRawValue(), input.getUnit(), input.getSourceId(), input.getReceivedAtMillis(),
                    state, input.getErrorCode(), input.getDetail());
            Map<String, SignalReading<?>> sources = readings.get(id);
            if (sources == null) {
                sources = new LinkedHashMap<String, SignalReading<?>>();
                readings.put(id, sources);
            }
            SignalReading<?> prior = sources.get(clean.getSourceId());
            if (prior != null && prior.getReceivedAtMillis() > clean.getReceivedAtMillis()) {
                // A combined value carries the time of its oldest input, which can be before the invalid sample it
                // follows. It is newer information, so only an earlier valid reading may refuse it.
                if (prior.isAvailable() || !clean.isAvailable()) return false;
                SignalReading<?> valid = lastValid.get(id);
                if (valid != null && valid.getSourceId().equals(clean.getSourceId())
                        && valid.getReceivedAtMillis() > clean.getReceivedAtMillis()) return false;
            }
            sources.remove(clean.getSourceId());
            sources.put(clean.getSourceId(), clean);
        }
        notifySignal(id);
        return true;
    }
    public synchronized SignalReading<?> getBaseSignal(String id) {
        requireText(id); requireOpen();
        Map<String, SignalReading<?>> sources = readings.get(id);
        SignalReading<?> best = null, latest = null;
        if (sources != null) for (SignalReading<?> item : sources.values()) {
            if (latest == null || item.getReceivedAtMillis() >= latest.getReceivedAtMillis()) latest = item;
            if (item.isAvailable() && fresh(item) && (best == null || preferred(item, best))) best = item;
        }
        if (best != null) { lastValid.put(id, best); return best; }
        if (latest == null) latest = lastValid.get(id);
        if (latest == null) {
            SignalState state = supportedSignals != null && !supportedSignals.contains(id)
                    ? SignalState.UNSUPPORTED : SignalState.NOT_RECEIVED;
            return SignalReading.unavailable(id, "session", 0, state, null, null);
        }
        SignalState state = latest.isAvailable() ? SignalState.STALE : latest.getState();
        return SignalReading.state(id, null, latest.getRawValue(), latest.getUnit(), latest.getSourceId(), latest.getReceivedAtMillis(), state, latest.getErrorCode(), latest.getDetail());
    }
    public synchronized SignalReading<?> getSignal(String id) { return project(getBaseSignal(id)); }
    /**
     * Reads several signals at one instant, in the given order, as {@link #getSignal} would. No input is
     * applied in between, so related signals such as selector and gear belong together.
     */
    public synchronized Map<String, SignalReading<?>> getSignals(java.util.Collection<String> ids) {
        requireOpen();
        if (ids == null) throw new IllegalArgumentException("ids required");
        Map<String, SignalReading<?>> result = new LinkedHashMap<String, SignalReading<?>>();
        for (String id : ids) result.put(id, getSignal(id));
        return Collections.unmodifiableMap(result);
    }
    private SignalReading<?> project(SignalReading<?> base) {
        String unit = base.getUnit(); String target = unit == null ? null : settings.getDisplayUnit(unit);
        if (target == null || target.equals(unit)) return base;
        Object value = base.getValue();
        if (value != null && !(value instanceof Number)) return base;
        Double converted = value == null ? null : Units.convert(((Number) value).doubleValue(), unit, target);
        SignalState state = value != null && converted == null ? SignalState.NOT_RECEIVED : base.getState();
        return SignalReading.state(base.getSignalId(), converted, base.getRawValue(), target, base.getSourceId(), base.getReceivedAtMillis(), state, base.getErrorCode(), base.getDetail());
    }
    public synchronized SignalReading<?> getLastValid(String id) { requireOpen(); requireText(id); return lastValid.get(id); }
    public Subscription subscribeSignal(String id, final SignalListener listener) {
        final Handle handle;
        Runnable notification;
        synchronized (this) {
            requireOpen();
            requireText(id);
            if (listener == null) throw new IllegalArgumentException("listener required");
            List<SignalListener> list = signalListeners.get(id);
            if (list == null) {
                list = new ArrayList<SignalListener>();
                signalListeners.put(id, list);
            }
            list.add(listener);
            handle = new Handle(list, listener);
            final SignalReading<?> initial = getSignal(id);
            if (!delivered.containsKey(id)) delivered.put(id, initial);
            notification = defer(new Runnable() {
                public void run() { if (!handle.isClosed()) sendSignal(listener, initial); }
            });
        }
        runInline(notification);
        return handle;
    }
    /** Call when time advances to emit freshness transitions without requiring a new packet. */
    public void refresh() {
        List<String> ids; synchronized (this) { requireOpen(); ids = new ArrayList<String>(signalListeners.keySet()); }
        for (String id : ids) notifySignal(id);
    }
    public boolean acceptRaw(String source, String kind, byte[] payload, long timestamp) {
        Runnable notification;
        synchronized (this) {
            requireOpen();
            requireText(source);
            requireText(kind);
            if (payload == null) throw new IllegalArgumentException("payload required");
            if (!settings.isRawEnabled()) return false;
            RawKey key = new RawKey(source, kind);
            RawSnapshot previous = raw.get(key);
            if (previous != null && previous.timestamp > timestamp) return false;
            final RawSnapshot snapshot = new RawSnapshot(source, kind, payload, timestamp);
            raw.put(key, snapshot);
            if (rawListeners.isEmpty()) return true;
            final List<RawListener> listeners = new ArrayList<RawListener>(rawListeners);
            notification = defer(new Runnable() {
                public void run() {
                    if (!isRawEnabled()) return;
                    for (RawListener listener : listeners) {
                        if (subscribed(rawListeners, listener)) {
                            try { listener.onRaw(snapshot); } catch (RuntimeException ignored) { }
                        }
                    }
                }
            });
        }
        runInline(notification);
        return true;
    }
    public synchronized RawSnapshot getRawSnapshot(String source, String kind) { requireOpen(); requireText(source); requireText(kind); return raw.get(new RawKey(source, kind)); }
    public synchronized List<RawSnapshot> getRawSnapshot() { return getRawSnapshots(); }
    public synchronized List<RawSnapshot> getRawSnapshots() { requireOpen(); return Collections.unmodifiableList(new ArrayList<RawSnapshot>(raw.values())); }
    public synchronized Subscription subscribeRaw(RawListener listener) {
        requireOpen(); if (listener == null) throw new IllegalArgumentException("listener required"); rawListeners.add(listener); return new Handle(rawListeners, listener);
    }
    public void close() {
        Lifecycle toClose;
        synchronized (this) { if (closed) return; closed = true; toClose = lifecycle; readings.clear(); lastValid.clear(); raw.clear(); delivered.clear(); statusListeners.clear(); signalListeners.clear(); rawListeners.clear(); }
        if (delivery != null) delivery.shutdownNow();
        try { if (toClose != null) toClose.close(); }
        finally { synchronized (this) { closeFinished = true; } }
    }
    /**
     * True once {@link #close()} has finished and no vehicle or system service call started by this session is
     * still running. Never blocks; allowed after close. A call the OEM service never answers keeps this false.
     */
    public boolean isTerminated() {
        Lifecycle owner;
        synchronized (this) { if (!closeFinished) return false; owner = lifecycle; }
        return !(owner instanceof TerminableLifecycle) || ((TerminableLifecycle) owner).isTerminated();
    }
    public void invalidateSignals() {
        List<String> ids;
        synchronized (this) { requireOpen(); readings.clear(); lastValid.clear(); ids = new ArrayList<String>(signalListeners.keySet()); }
        for (String id : ids) notifySignal(id);
    }
    /** Clear a disconnected source so another valid source can be selected immediately. */
    public void invalidateSource(String sourceId) {
        requireText(sourceId);
        List<String> affected = new ArrayList<String>();
        synchronized (this) {
            requireOpen();
            for (Map.Entry<String, Map<String, SignalReading<?>>> entry : readings.entrySet()) {
                if (entry.getValue().remove(sourceId) != null) affected.add(entry.getKey());
            }
        }
        for (String id : affected) notifySignal(id);
    }

    /** Clear vehicle-specific samples while preserving independent signals and raw snapshots. */
    public void invalidateVehicleSignals() {
        List<String> ids = new ArrayList<String>();
        synchronized (this) {
            requireOpen();
            for (Map.Entry<String, Boolean> entry : specific.entrySet()) if (Boolean.TRUE.equals(entry.getValue())) {
                String id = entry.getKey(); readings.remove(id); lastValid.remove(id); ids.add(id);
            }
        }
        for (String id : ids) notifySignal(id);
    }
    public synchronized boolean isClosed() { return closed; }
    private boolean fresh(SignalReading<?> item) {
        long age = clock.nowMillis() - item.getReceivedAtMillis(); long timeout = settings.getTimeoutMillis();
        String id = item.getSignalId();
        if (id.endsWith(".connection") || id.equals("vehicle.ignition") || id.equals("vehicle.rear_view")
                || id.equals("transmission.type") || id.startsWith("phone.")) {
            return age >= 0;
        }
        if (vehicleType == VehicleType.JS_KR && id.equals("experimental.fuel_economy")) {
            timeout = 2000L;
        } else if (vehicleType == VehicleType.JS_KR && id.startsWith("transmission.dct_temperature.")) {
            timeout = 5000L;
        } else if (settings.profileTimeouts && vehicleType == VehicleType.JS_KR) {
            if (id.equals("environment.ambient_temperature") || id.startsWith("tire.pressure.")) {
                timeout = Long.MAX_VALUE;
            } else if (id.equals("engine.oil_temperature") || id.equals("engine.coolant_temperature")
                    || id.equals("engine.intake_temperature") || id.startsWith("electrical.battery_")
                    || id.startsWith("cluster.") || id.equals("vehicle.display_restriction")) {
                timeout = 60000L;
            } else {
                timeout = 2000L;
            }
        }
        return age >= 0 && age < timeout;
    }
    private static boolean preferred(SignalReading<?> a, SignalReading<?> b) {
        boolean ah = a.getSourceId().toLowerCase(java.util.Locale.US).startsWith("hscan"), bh = b.getSourceId().toLowerCase(java.util.Locale.US).startsWith("hscan");
        return ah != bh ? ah : a.getReceivedAtMillis() >= b.getReceivedAtMillis();
    }
    private void notifySignal(String id) {
        Runnable notification;
        synchronized (this) {
            if (closed) return;
            final SignalReading<?> reading = getSignal(id);
            if (equivalent(delivered.get(id), reading)) return;
            delivered.put(id, reading);
            final List<SignalListener> list = signalListeners.get(id);
            if (list == null || list.isEmpty()) return;
            final List<SignalListener> listeners = new ArrayList<SignalListener>(list);
            notification = defer(new Runnable() {
                public void run() {
                    for (SignalListener listener : listeners) {
                        if (subscribed(list, listener)) sendSignal(listener, reading);
                    }
                }
            });
        }
        runInline(notification);
    }

    private static void sendSignal(SignalListener listener, SignalReading<?> reading) {
        try { listener.onSignal(reading); } catch (RuntimeException ignored) { }
    }

    private synchronized boolean subscribed(List<?> listeners, Object listener) {
        return !closed && listeners.contains(listener);
    }

    // Called under the state monitor so Android events enter the worker in publication order.
    private Runnable defer(Runnable work) {
        if (delivery == null) return work;
        delivery.execute(work);
        return null;
    }

    private static void runInline(Runnable work) {
        if (work != null) work.run();
    }

    private static boolean eq(Object a, Object b) { return a == b || (a != null && a.equals(b)); }
    private static boolean equivalent(SignalReading<?> a, SignalReading<?> b) {
        return a != null && a.getState() == b.getState() && a.getReceivedAtMillis() == b.getReceivedAtMillis() && eq(a.getValue(), b.getValue()) && eq(a.getRawValue(), b.getRawValue()) && eq(a.getSourceId(), b.getSourceId()) && eq(a.getUnit(), b.getUnit()) && eq(a.getErrorCode(), b.getErrorCode()) && eq(a.getDetail(), b.getDetail());
    }
    private static void checkScalar(Object value) {
        if (value != null && !(value instanceof String) && !(value instanceof Boolean) && !(value instanceof Byte) && !(value instanceof Short) && !(value instanceof Integer) && !(value instanceof Long) && !(value instanceof Float) && !(value instanceof Double) && !(value instanceof Character)) throw new IllegalArgumentException("value must be an immutable scalar");
    }
    private static void requireText(String value) { if (value == null || value.trim().length() == 0) throw new IllegalArgumentException("text required"); }
    private void requireOpen() { if (closed) throw new IllegalStateException("session closed"); }
}
