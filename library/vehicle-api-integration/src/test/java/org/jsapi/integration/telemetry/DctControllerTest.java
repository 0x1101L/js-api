package org.jsapi.integration.telemetry;

import java.util.Arrays;
import java.util.HashSet;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.plugin.VehicleSession;
import org.jsapi.plugin.VehicleType;

/** Virtual time and an injected transport exercise the polling and session contracts. */
public final class DctControllerTest {
    private static final class Time implements DctController.Clock, VehicleSession.Clock {
        long value;
        public long now() { return value; }
        public long nowMillis() { return value; }
    }
    private static final class Fake implements DctTransport {
        int registrations, removals, requests;
        byte[] header, payload;
        Listener listener;
        public void register(Listener value) { registrations++; listener = value; }
        public void unregister() { removals++; listener = null; }
        public void request(byte[] h, byte[] p) { requests++; header = h; payload = p; }
        void reply(byte[] value) { listener.onReply(value); }
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static byte[] reply(int odd, int even) {
        byte[] value = new byte[36]; value[0] = 0x62; value[1] = 1; value[2] = (byte) 0xa4;
        value[32] = (byte) (odd >>> 8); value[33] = (byte) odd;
        value[34] = (byte) (even >>> 8); value[35] = (byte) even;
        return value;
    }
    public static void run() {
        final Time time = new Time();
        final Fake fake = new Fake();
        final VehicleSession session = new VehicleSession(VehicleType.JS_KR, VehicleSession.Settings.profileDefaults(false), time, false);
        session.setStatus(VehicleSession.Mode.NORMAL, null);
        session.setSupportedSignals(new HashSet<String>(Arrays.asList("transmission.dct_temperature.odd", "transmission.dct_temperature.even")));
        final DctController dct = new DctController(fake, time, new DctController.Sink() {
            public void onTemperature(String id, Float value, long at) {
                if (value == null) session.acceptSignal(SignalReading.unavailable(id, "dct", at, SignalState.NOT_RECEIVED, null, null), true);
                else session.acceptSignal(SignalReading.available(id, value, null, "°C", "dct", at), true);
            }
        });
        check(session.getSignal("transmission.dct_temperature.odd").getValue() == null, "initial null");
        VehicleSession.Settings off = session.getSettings();
        VehicleSession.Settings auto = off.withDctTemperatureEnabled(true);
        VehicleSession.Settings manual = auto.withTransmissionType(VehicleSession.Settings.TransmissionType.MANUAL);
        VehicleSession.Settings explicit = auto.withTransmissionType(VehicleSession.Settings.TransmissionType.DCT);
        check(!DctController.permits(true, true, true, off, "DCT"), "setting off gate");
        check(!DctController.permits(true, true, true, auto, "UNKNOWN"), "unknown gate");
        check(!DctController.permits(true, true, true, manual, "DCT"), "manual gate");
        check(!DctController.permits(true, false, true, explicit, "DCT"), "ignition gate");
        check(!DctController.permits(false, true, true, explicit, "DCT"), "session gate");
        check(!DctController.permits(true, true, false, explicit, "DCT"), "profile gate");
        check(DctController.permits(true, true, true, explicit, "UNKNOWN"), "explicit DCT gate");
        check(DctController.permits(true, true, true, auto, "DCT"), "inferred DCT gate");
        dct.tick(); check(fake.requests == 0 && fake.registrations == 0, "off sends zero");
        // Unknown/manual transmission and ignition off close the same gate used by the lifecycle.
        dct.setEnabled(false); dct.tick(); check(fake.requests == 0, "non-DCT sends zero");
        dct.setEnabled(true); dct.tick();
        check(fake.requests == 1 && fake.registrations == 1, "start");
        check(Arrays.equals(fake.header, new byte[] {(byte)0xc7,0x40,(byte)0x80,0x40,(byte)0xa6})
                && Arrays.equals(fake.payload, new byte[] {0x22,1,(byte)0xa4}), "request bytes");
        fake.reply(reply(20, 170));
        check(Float.valueOf(0).equals(session.getSignal("transmission.dct_temperature.odd").getValue()), "zero odd");
        check(Float.valueOf(300).equals(session.getSignal("transmission.dct_temperature.even").getValue()), "even maximum");
        time.value = 3499; dct.tick(); check(fake.requests == 1, "interval before 3500");
        time.value = 3500; dct.tick(); check(fake.requests == 2, "interval 3500");
        fake.reply(reply(0, 171));
        check(Float.valueOf(-40).equals(session.getSignal("transmission.dct_temperature.odd").getValue()), "odd minimum");
        check(session.getSignal("transmission.dct_temperature.even").getValue() == null, "invalid even");
        time.value = 8499; check(session.getSignal("transmission.dct_temperature.odd").getValue() != null, "fresh before 5000");
        time.value = 8500; check(session.getSignal("transmission.dct_temperature.odd").getState() == SignalState.STALE, "expires at 5000");
        dct.setEnabled(false); check(fake.removals == 1 && fake.listener == null, "off unregisters once");
        dct.tick(); check(fake.requests == 2, "off sends zero after stop");
        dct.setEnabled(true); dct.tick(); check(fake.requests == 3 && fake.registrations == 2, "restart after on");
        time.value = 10999; dct.tick(); check(fake.requests == 3 && fake.removals == 1, "timeout before 2500");
        time.value = 11000; dct.tick(); check(fake.requests == 3, "timeout at 2500");
        time.value = 14499; dct.tick(); check(fake.requests == 3, "retry interval before 3500");
        time.value = 14500; dct.tick(); check(fake.requests == 4, "second request");
        time.value = 17000; dct.tick();
        time.value = 20500; dct.tick(); check(fake.requests == 5, "third request");
        time.value = 23000; dct.tick(); check(fake.removals == 2 && fake.listener == null, "third failure unregisters");
        time.value = 50000; dct.tick(); check(fake.requests == 5, "exhausted remains stopped");
        dct.setEnabled(false); dct.setEnabled(true); dct.tick();
        check(fake.requests == 6 && fake.registrations == 3, "off-on clears exhaustion");
        dct.close(); dct.close(); check(fake.removals == 3, "close unregisters exactly once");
        session.close();
        crossThreadReply();
        System.out.println("PASS DCT fake transport lifecycle, timing, parsing and expiry");
    }

    /** A Binder service may answer on another thread before request() returns. */
    private static void crossThreadReply() {
        final Time time = new Time();
        final Float[] odd = new Float[1];
        final boolean[] finished = new boolean[1];
        final DctTransport.Listener[] listener = new DctTransport.Listener[1];
        DctTransport transport = new DctTransport() {
            public void register(Listener value) { listener[0] = value; }
            public void unregister() { listener[0] = null; }
            public void request(byte[] h, byte[] p) throws Exception {
                Thread reply = new Thread(new Runnable() { public void run() {
                    listener[0].onReply(reply(100, 101));
                    synchronized (finished) { finished[0] = true; }
                } });
                reply.start();
                reply.join(2000L);
            }
        };
        DctController dct = new DctController(transport, time, new DctController.Sink() {
            public void onTemperature(String id, Float value, long at) {
                if (id.endsWith(".odd") && value != null) odd[0] = value;
            }
        });
        dct.setEnabled(true);
        dct.tick();
        synchronized (finished) { check(finished[0], "reply on another thread during request does not block"); }
        check(odd[0] != null && odd[0].floatValue() == 160f, "cross-thread reply accepted");
        dct.close();
    }
}
