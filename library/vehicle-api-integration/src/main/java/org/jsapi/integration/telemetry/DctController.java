package org.jsapi.integration.telemetry;

/**
 * Serialized, single-flight JS DCT polling; tick uses monotonic milliseconds.
 * Transport calls (Binder transactions on a device) run outside this object's lock, so a reply
 * delivered on another thread before {@code request} returns cannot deadlock against {@link #tick()}.
 */
public final class DctController {
    public interface Clock { long now(); }
    public interface Sink { void onTemperature(String id, Float value, long at); }
    private static final String ODD = "transmission.dct_temperature.odd";
    private static final String EVEN = "transmission.dct_temperature.even";
    private static final byte[] HEADER = {(byte) 0xc7, 0x40, (byte) 0x80, 0x40, (byte) 0xa6};
    private static final byte[] PAYLOAD = {0x22, 0x01, (byte) 0xa4};
    private final DctTransport transport;
    private final Clock clock;
    private final Sink sink;
    private boolean enabled, registered, waiting, exhausted, closed, calling, unregisterPending;
    private long deadline, next;
    private int failures;
    private int generation;
    private int unregistering;

    public DctController(DctTransport transport, Clock clock, Sink sink) {
        if (transport == null || clock == null || sink == null) throw new IllegalArgumentException("transport, clock and sink required");
        this.transport = transport; this.clock = clock; this.sink = sink;
    }
    /** Unknown automatic inference never permits a diagnostic request. */
    public static boolean permits(boolean active, boolean ignition, boolean jsProfile,
            org.jsapi.plugin.VehicleSession.Settings settings, String inferredTransmission) {
        if (!active || !ignition || !jsProfile || settings == null || !settings.isDctTemperatureEnabled()) return false;
        org.jsapi.plugin.VehicleSession.Settings.TransmissionType type = settings.getTransmissionType();
        return type == org.jsapi.plugin.VehicleSession.Settings.TransmissionType.DCT
                || type == org.jsapi.plugin.VehicleSession.Settings.TransmissionType.AUTO && "DCT".equals(inferredTransmission);
    }
    public void setEnabled(boolean value) {
        setEnabledDeferred(value);
        flushUnregister();
    }
    /**
     * Like {@link #setEnabled(boolean)} but leaves a needed transport unregistration for
     * {@link #flushUnregister()}, so a caller holding its own lock can unregister after releasing it.
     */
    public void setEnabledDeferred(boolean value) {
        synchronized (this) {
            if (closed || value == enabled) return;
            enabled = value;
            if (!value) {
                stop();
                sink.onTemperature(ODD, null, clock.now());
                sink.onTemperature(EVEN, null, clock.now());
            } else { failures = 0; exhausted = false; next = clock.now(); }
        }
    }
    public void tick() {
        final int token;
        final boolean register, go;
        final long now;
        synchronized (this) {
            now = clock.now();
            boolean ready = !closed && enabled && !exhausted && !calling;
            if (ready && waiting) {
                if (now < deadline) ready = false;
                else completeFailure(now);
            }
            if (exhausted || now < next) ready = false;
            go = ready;
            if (ready) {
                register = !registered;
                token = register ? ++generation : generation;
                calling = true;
            } else { register = false; token = 0; }
        }
        flushUnregister();
        if (!go) return;
        try {
            if (register) {
                transport.register(new DctTransport.Listener() {
                    public void onReply(byte[] response) { accept(token, response); }
                });
                synchronized (this) {
                    if (token != generation || closed || !enabled) { calling = false; unregisterPending = true; }
                    else registered = true;
                }
            }
            boolean send;
            synchronized (this) {
                send = calling && token == generation && !closed && enabled;
                if (send) { waiting = true; deadline = now + 2500; }
                else calling = false;
            }
            if (send) transport.request(HEADER.clone(), PAYLOAD.clone());
            synchronized (this) { calling = false; }
        } catch (Exception e) {
            failed(token, now);
        } catch (LinkageError e) {
            failed(token, now);
        }
        flushUnregister();
    }
    private synchronized void failed(int token, long now) {
        calling = false;
        if (token == generation) { stop(); next = now + 5000; }
    }
    /** Runs a pending transport unregistration with no lock of this object held. */
    public void flushUnregister() {
        synchronized (this) {
            if (!unregisterPending) return;
            unregisterPending = false;
            unregistering++;
        }
        try { transport.unregister(); } catch (Exception ignored) { } catch (LinkageError ignored) { }
        finally { synchronized (this) { unregistering--; } }
    }
    private void accept(int token, byte[] reply) {
        acceptLocked(token, reply);
        flushUnregister();
    }
    private synchronized void acceptLocked(int token, byte[] reply) {
        if (closed || !enabled || !waiting || token != generation) return;
        long now = clock.now();
        if (now >= deadline) { completeFailure(now); return; }
        if (reply == null || reply.length < 36 || reply[0] != 0x62 || reply[1] != 1 || (reply[2] & 255) != 0xa4) {
            completeFailure(now); return;
        }
        waiting = false; failures = 0; next = now + 3500;
        sink.onTemperature(ODD, temperature(reply, 32), now);
        sink.onTemperature(EVEN, temperature(reply, 34), now);
    }
    private static Float temperature(byte[] reply, int offset) {
        int raw = ((reply[offset] & 255) << 8) | (reply[offset + 1] & 255);
        int value = raw * 2 - 40;
        return value <= 300 ? Float.valueOf(value) : null;
    }
    private void completeFailure(long now) {
        waiting = false;
        if (++failures >= 3) { exhausted = true; stop(); }
        else next = now + 3500;
    }
    /** Call with this object's lock held; the transport is unregistered later by {@link #flushUnregister()}. */
    private void stop() {
        waiting = false; generation++;
        if (registered) { registered = false; unregisterPending = true; }
    }
    /** No transport call is running or owed. */
    public synchronized boolean isIdle() { return !calling && !unregisterPending && unregistering == 0; }
    public void close() {
        synchronized (this) { if (closed) return; closed = true; enabled = false; stop(); }
        flushUnregister();
    }
}
