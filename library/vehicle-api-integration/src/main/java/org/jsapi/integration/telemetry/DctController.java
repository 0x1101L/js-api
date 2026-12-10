package org.jsapi.integration.telemetry;

/** Serialized, single-flight JS DCT polling; tick uses monotonic milliseconds. */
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
    private boolean enabled, registered, waiting, exhausted, closed;
    private long deadline, next;
    private int failures;
    private int generation;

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
    public synchronized void setEnabled(boolean value) {
        if (closed || value == enabled) return;
        enabled = value;
        if (!value) {
            stop();
            sink.onTemperature(ODD, null, clock.now());
            sink.onTemperature(EVEN, null, clock.now());
        } else { failures = 0; exhausted = false; next = clock.now(); }
    }
    public synchronized void tick() {
        if (closed || !enabled || exhausted) return;
        long now = clock.now();
        if (waiting) {
            if (now < deadline) return;
            completeFailure(now);
            if (exhausted) return;
        }
        if (now < next) return;
        try {
            if (!registered) {
                final int token = ++generation;
                transport.register(new DctTransport.Listener() {
                    public void onReply(byte[] response) { accept(token, response); }
                });
                registered = true;
            }
            waiting = true; deadline = now + 2500;
            transport.request(HEADER.clone(), PAYLOAD.clone());
        } catch (Exception e) {
            stop(); next = now + 5000;
        } catch (LinkageError e) {
            stop(); next = now + 5000;
        }
    }
    private synchronized void accept(int token, byte[] reply) {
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
    private void stop() {
        waiting = false; generation++;
        if (registered) {
            registered = false;
            try { transport.unregister(); } catch (Exception ignored) { } catch (LinkageError ignored) { }
        }
    }
    public synchronized void close() { if (!closed) { closed = true; enabled = false; stop(); } }
}
