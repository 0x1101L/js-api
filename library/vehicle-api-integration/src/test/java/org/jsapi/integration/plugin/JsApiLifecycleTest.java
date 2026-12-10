package org.jsapi.integration.plugin;

import org.jsapi.integration.telemetry.DctController;
import org.jsapi.integration.telemetry.DctTransport;
import org.jsapi.plugin.VehicleSession;
import org.jsapi.plugin.VehicleType;

/** Exercises the production lifecycle with a deterministic clock and transport. */
public final class JsApiLifecycleTest {
    private static final class Time implements DctController.Clock, VehicleSession.Clock {
        long now = 100;
        public long now() { return now; }
        public long nowMillis() { return now; }
    }
    private static final class Fake implements DctTransport {
        int registrations, removals, requests;
        Listener listener;
        public void register(Listener value) { registrations++; listener = value; }
        public void unregister() { removals++; listener = null; }
        public void request(byte[] header, byte[] payload) { requests++; }
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private static byte[] selector(int value) {
        byte[] frame = new byte[264];
        int[] header = {255,11,142,1,139,199,1,0,199,1,0,0x1d,8,0,value};
        for (int i = 0; i < header.length; i++) frame[i] = (byte) header[i];
        for (int i = 0; i < 263; i++) frame[263] ^= frame[i];
        return frame;
    }
    public static void run() {
        Time time = new Time();
        Fake fake = new Fake();
        VehicleSession.Settings base = VehicleSession.Settings.profileDefaults(false)
                .withTransmissionType(VehicleSession.Settings.TransmissionType.DCT);
        VehicleSession session = new VehicleSession(VehicleType.JS_KR, base, time, false);
        session.setStatus(VehicleSession.Mode.NORMAL, null);
        JsApi.ReaderLifecycle lifecycle = new JsApi.ReaderLifecycle(null, session, VehicleType.JS_KR,
                true, fake, time, false);
        session.attachLifecycle(lifecycle);
        lifecycle.acceptIgnition(true, false);
        lifecycle.tickDct();
        check(fake.requests == 0 && fake.listener == null, "disabled does not send");
        VehicleSession.Settings enabled = base.withDctTemperatureEnabled(true);
        session.updateSettings(enabled);
        lifecycle.tickDct();
        check(fake.requests == 1 && fake.registrations == 1 && fake.listener != null, "setting starts DCT");
        session.updateSettings(base);
        check(fake.removals == 1 && fake.listener == null, "setting off unregisters");
        time.now += 10000;
        lifecycle.tickDct();
        check(fake.requests == 1, "setting off stops requests");
        session.updateSettings(enabled);
        lifecycle.tickDct();
        check(fake.requests == 2 && fake.registrations == 2, "setting on restarts");
        session.updateSettings(enabled.withTransmissionType(VehicleSession.Settings.TransmissionType.MANUAL));
        check(fake.removals == 2 && fake.listener == null, "manual unregisters");
        time.now += 10000;
        lifecycle.tickDct();
        check(fake.requests == 2, "manual stops requests");
        session.updateSettings(enabled);
        lifecycle.tickDct();
        check(fake.requests == 3 && fake.registrations == 3, "DCT restarts after manual");

        byte[] gear = new byte[19]; gear[4] = 2;
        lifecycle.acceptAdditional(gear, ++time.now);
        check(Integer.valueOf(2).equals(session.getSignal("transmission.gear").getValue()), "initial gear");
        lifecycle.acceptRearView(1);
        check(session.getSignal("transmission.gear").getValue() == null, "reverse clears gear immediately");
        lifecycle.acceptAdditional(gear, ++time.now);
        check(session.getSignal("transmission.gear").getValue() == null, "reverse blocks gear receipts");
        lifecycle.acceptRearView(0);
        check(session.getSignal("transmission.gear").getValue() == null, "leaving reverse does not revive gear");
        lifecycle.acceptAdditional(gear, ++time.now);
        check(Integer.valueOf(2).equals(session.getSignal("transmission.gear").getValue()), "new gear after reverse");
        lifecycle.acceptHscan(selector(6), ++time.now);
        check(session.getSignal("transmission.gear").getValue() == null, "neutral clears previous gear");
        check("N".equals(session.getSignal("transmission.selector").getValue()), "neutral selector");
        lifecycle.acceptAdditional(gear, ++time.now);
        lifecycle.acceptHscan(selector(0), ++time.now);
        check(session.getSignal("transmission.gear").getValue() == null, "park clears previous gear");
        check("P".equals(session.getSignal("transmission.selector").getValue()), "park selector");
        lifecycle.acceptRearView(1);
        lifecycle.acceptIgnition(false, false);
        check(fake.removals == 3 && fake.listener == null, "ignition off unregisters");
        lifecycle.acceptAdditional(gear, ++time.now);
        check(session.getSignal("transmission.gear").getValue() == null, "ignition off rejects gear");
        lifecycle.acceptIgnition(true, false);
        lifecycle.acceptAdditional(gear, ++time.now);
        check(session.getSignal("transmission.gear").getValue() == null, "reverse retained across ignition");
        lifecycle.acceptRearView(0);
        check(session.getSignal("transmission.gear").getValue() == null, "clear does not restore gear");
        lifecycle.acceptAdditional(gear, ++time.now);
        check(Integer.valueOf(2).equals(session.getSignal("transmission.gear").getValue()), "new gear after ignition");
        lifecycle.tickDct();
        check(fake.requests == 4 && fake.registrations == 4, "ignition on restarts DCT");
        session.close();
        session.close();
        check(fake.removals == 4 && fake.listener == null, "session close unregisters exactly once");
        lifecycle.tickDct();
        check(fake.requests == 4 && fake.removals == 4, "closed session remains stopped");
        System.out.println("PASS JsApi lifecycle settings, session close, reverse and ignition");
    }
}
