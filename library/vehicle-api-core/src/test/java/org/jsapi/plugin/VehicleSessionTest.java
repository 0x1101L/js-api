package org.jsapi.plugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;

public final class VehicleSessionTest {
    static final class Time implements VehicleSession.Clock { long now; public long nowMillis() { return now; } }
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    private static void snapshots() {
        Time time = new Time(); time.now = 100;
        VehicleSession s = new VehicleSession(VehicleType.JS_KR, VehicleSession.Settings.profileDefaults(false).withUnit("km/h", "mph"), time);
        s.setStatus(VehicleSession.Mode.NORMAL, null);
        s.setSupportedSignals(new java.util.HashSet<String>(Arrays.asList("vehicle.speed", "engine.rpm", "vehicle.rear_view")));
        s.acceptSignal(SignalReading.available("vehicle.speed", 100, 100, "km/h", "micom", 100), true);
        s.acceptSignal(SignalReading.available("vehicle.rear_view", true, 1, null, "pgs", 100), false);
        java.util.Map<String, SignalReading<?>> read = s.getSignals(Arrays.asList("engine.rpm", "vehicle.speed", "none", "vehicle.rear_view"));
        check(new ArrayList<String>(read.keySet()).equals(Arrays.asList("engine.rpm", "vehicle.speed", "none", "vehicle.rear_view")));
        check(read.get("engine.rpm").getState() == SignalState.NOT_RECEIVED && read.get("none").getState() == SignalState.UNSUPPORTED);
        check(Math.abs(((Number) read.get("vehicle.speed").getValue()).doubleValue() - 62.137119) < 0.001);
        try { read.clear(); throw new AssertionError(); } catch (UnsupportedOperationException expected) { }
        // Later input does not change a snapshot that was already read.
        time.now += 60000;
        check(read.get("vehicle.speed").getState() == SignalState.AVAILABLE);
        java.util.Map<String, SignalReading<?>> later = s.getSignals(Arrays.asList("vehicle.speed", "vehicle.rear_view"));
        check(later.get("vehicle.speed").getState() == SignalState.STALE);
        check(Boolean.TRUE.equals(later.get("vehicle.rear_view").getValue()));
        s.invalidateVehicleSignals();
        check(Boolean.TRUE.equals(s.getSignal("vehicle.rear_view").getValue()));
        try { s.getSignals(null); throw new AssertionError(); } catch (IllegalArgumentException expected) { }
        s.close();
        try { s.getSignals(Arrays.asList("vehicle.speed")); throw new AssertionError(); } catch (IllegalStateException expected) { }
    }
    /** Combined values carry the time of their oldest input, possibly before the invalid sample they follow. */
    private static void combinedAfterInvalid() {
        Time time = new Time(); time.now = 2000;
        VehicleSession s = new VehicleSession(VehicleType.JS_KR, VehicleSession.Settings.profileDefaults(false), time);
        s.setStatus(VehicleSession.Mode.NORMAL, null);
        String id = "engine.torque";
        check(s.acceptSignal(SignalReading.available(id, 1, null, "N\u00b7m", "derived", 1000), true));
        check(s.acceptSignal(SignalReading.unavailable(id, "derived", 1800, SignalState.NOT_RECEIVED, null, null), true));
        check(!s.acceptSignal(SignalReading.available(id, 2, null, "N\u00b7m", "derived", 999), true));
        check(s.getSignal(id).getState() == SignalState.NOT_RECEIVED);
        check(s.acceptSignal(SignalReading.available(id, 3, null, "N\u00b7m", "derived", 1500), true));
        check(s.getSignal(id).getValue().equals(3) && s.getSignal(id).getReceivedAtMillis() == 1500);
        time.now = 3499; check(s.getSignal(id).isAvailable());
        time.now = 3500; check(s.getSignal(id).getState() == SignalState.STALE);
        check(!s.acceptSignal(SignalReading.unavailable(id, "derived", 1499, SignalState.NOT_RECEIVED, null, null), true));
        s.close();
    }
    private static void termination() {
        VehicleSession plain = new VehicleSession(VehicleType.JS_KR, false, 20, new Time());
        check(!plain.isTerminated()); plain.close(); check(plain.isTerminated());
        final boolean[] state = new boolean[2];
        VehicleSession s = new VehicleSession(VehicleType.JS_KR, false, 20, new Time());
        s.attachLifecycle(new VehicleSession.TerminableLifecycle() {
            public void start() { } public void close() { state[0] = true; } public boolean isTerminated() { return state[1]; }
        });
        state[1] = true; check(!s.isTerminated());
        state[1] = false; s.close(); check(state[0] && !s.isTerminated());
        state[1] = true; check(s.isTerminated());
        // A lifecycle that fails half way must be closed, whatever it throws.
        final int[] closes = {0};
        VehicleSession broken = new VehicleSession(VehicleType.JS_KR, false, 20, new Time());
        try {
            broken.attachLifecycle(new VehicleSession.Lifecycle() {
                public void start() { throw new NoClassDefFoundError("test"); } public void close() { closes[0]++; }
            });
            throw new AssertionError();
        } catch (NoClassDefFoundError expected) { }
        check(closes[0] == 1 && broken.isClosed());
    }
    public static void main(String[] args) throws InterruptedException {
        combinedAfterInvalid();
        termination();
        Time time = new Time(); time.now = 100;
        VehicleSession.Settings defaults = VehicleSession.Settings.profileDefaults(true);
        check(!defaults.isDctTemperatureEnabled() && defaults.getTransmissionType() == VehicleSession.Settings.TransmissionType.AUTO);
        VehicleSession.Settings configured = defaults.withDctTemperatureEnabled(true)
                .withTransmissionType(VehicleSession.Settings.TransmissionType.MANUAL).withUnit("°C", "°F");
        check(configured.isDctTemperatureEnabled() && configured.getTransmissionType() == VehicleSession.Settings.TransmissionType.MANUAL);
        check(configured.isRawEnabled() && configured.getTimeoutMillis() == defaults.getTimeoutMillis());
        check(!defaults.isDctTemperatureEnabled() && defaults.getDisplayUnit("°C") == null);
        VehicleSession s = new VehicleSession(VehicleType.JS_KR, true, 20, time);
        final int[] events = new int[3];
        s.attachLifecycle(new VehicleSession.Lifecycle() { public void start() { events[0]++; } public void close() { events[1]++; } });
        s.subscribeStatus(new VehicleSession.StatusListener() { public void onStatus(VehicleSession.Status status) { events[2]++; } });
        check(events[0] == 1 && events[2] == 1);
        check(!s.acceptSignal(SignalReading.available("speed", 0, 0, "km/h", "hscan_mux", 100), true));
        s.setStatus(VehicleSession.Mode.NORMAL, null);
        s.acceptSignal(SignalReading.available("speed", 0, 0, "km/h", "hscan_mux", 100), true);
        time.now = 110;
        s.acceptSignal(SignalReading.available("speed", 15, 15, "km/h", "other", 110), true);
        check(s.getSignal("speed").getValue().equals(0));
        time.now = 121; check(s.getSignal("speed").getValue().equals(15));
        time.now = 131; check(s.getSignal("speed").getState() == SignalState.STALE && s.getSignal("speed").getValue() == null);
        check(s.getLastValid("speed").getValue().equals(15));
        s.acceptSignal(SignalReading.state("flag", false, false, null, "other", 131, SignalState.ERROR, null, null), false);
        check(s.getSignal("flag").getValue() == null);
        byte[] data = {1}; check(s.acceptRaw("other", "frame", data, 131)); data[0] = 2;
        byte[] result = s.getRawSnapshot("other", "frame").getPayload(); check(result[0] == 1); result[0] = 3;
        check(s.getRawSnapshot("other", "frame").getPayload()[0] == 1);
        s.setStatus(VehicleSession.Mode.LIMITED, "profile mismatch");
        check(s.getSignal("speed").getState() == SignalState.NOT_RECEIVED && s.getLastValid("speed") == null);
        check(s.getRawSnapshot("other", "frame") != null);
        s.invalidateSignals(); s.close(); s.close(); check(events[1] == 1 && s.isClosed());
        snapshots();
        VehicleSession v = new VehicleSession(VehicleType.JS_KR, VehicleSession.Settings.profileDefaults(true), time);
        v.setStatus(VehicleSession.Mode.NORMAL, null);
        java.util.Set<String> ids = new java.util.HashSet<String>(); ids.add("vehicle.speed"); v.setSupportedSignals(ids);
        check(v.getSignal("missing").getState() == SignalState.UNSUPPORTED);
        check(v.getSignal("vehicle.speed").getState() == SignalState.NOT_RECEIVED);
        final int[] notifications = {0};
        v.subscribeSignal("vehicle.speed", new VehicleSession.SignalListener() { public void onSignal(SignalReading<?> r) { notifications[0]++; throw new IllegalStateException(); } });
        v.subscribeSignal("vehicle.speed", new VehicleSession.SignalListener() { public void onSignal(SignalReading<?> r) { notifications[0]++; } });
        v.refresh(); check(notifications[0] == 2);
        v.acceptSignal(SignalReading.available("vehicle.speed", 100, 100, "km/h", "hscan", time.now), true);
        check(notifications[0] == 4); long timestamp = v.getSignal("vehicle.speed").getReceivedAtMillis();
        v.updateSettings(VehicleSession.Settings.profileDefaults(true).withUnit("km/h", "mph"));
        check(Math.abs(((Number) v.getSignal("vehicle.speed").getValue()).doubleValue() - 62.137119) < 0.001);
        check(v.getBaseSignal("vehicle.speed").getValue().equals(100) && v.getSignal("vehicle.speed").getReceivedAtMillis() == timestamp);
        v.refresh(); check(notifications[0] == 6);
        time.now += 2001; v.refresh(); check(v.getSignal("vehicle.speed").getState() == SignalState.STALE && notifications[0] == 8);
        v.acceptSignal(SignalReading.available("vehicle.speed", null, null, "km/h", "hscan", time.now), true);
        check(v.getSignal("vehicle.speed").getState() == SignalState.ERROR);
        v.acceptSignal(SignalReading.available("vehicle.display_restriction", false, false, null, "oem", time.now), false);
        v.invalidateVehicleSignals();
        check(Boolean.FALSE.equals(v.getSignal("vehicle.display_restriction").getValue()));
        check(v.getSignal("vehicle.speed").getState() == SignalState.NOT_RECEIVED);
        check(v.getSupportedSignals().contains("vehicle.speed"));
        try { v.getSupportedSignals().clear(); throw new AssertionError(); } catch (UnsupportedOperationException expected) { }
        check(Units.convert(0, "km/L", "L/100km") == null);
        check(v.getRawSnapshot().isEmpty());
        v.acceptSignal(SignalReading.available("vehicle.speed", 80, null, "km/h", "micom", time.now), true);
        v.acceptSignal(SignalReading.available("vehicle.speed", 90, null, "km/h", "hscan", time.now), true);
        check(v.getBaseSignal("vehicle.speed").getValue().equals(90));
        v.invalidateSource("hscan");
        check(v.getBaseSignal("vehicle.speed").getValue().equals(80));
        v.invalidateSource("micom");
        check(v.getSignal("vehicle.speed").getState() == SignalState.STALE);
        check(v.getLastValid("vehicle.speed").getValue().equals(80));
        v.acceptRaw("hscan", "02", new byte[] {1}, 1);
        v.acceptRaw("hscan", "08", new byte[] {2}, 2);
        v.acceptRaw("hscan", "02", new byte[] {3}, 3);
        check(v.getRawSnapshot().size() == 2);
        check(v.getRawSnapshot("hscan", "02").getPayload()[0] == 3);
        VehicleSession independent = new VehicleSession(VehicleType.PD_KR, true, 20, time);
        independent.acceptRaw("hscan", "02", new byte[] {4}, 3);
        v.close();
        check(independent.getRawSnapshot("hscan", "02").getPayload()[0] == 4);
        independent.close();
        checkAsyncDelivery();
        System.out.println("VehicleSessionTest passed");
    }

    private static void checkAsyncDelivery() throws InterruptedException {
        Time time = new Time();
        time.now = 10;
        VehicleSession session = new VehicleSession(VehicleType.JS_KR,
                VehicleSession.Settings.profileDefaults(true), time, true);
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch received = new CountDownLatch(3);
        final List<Integer> events = new ArrayList<Integer>();
        try {
            session.subscribeSignal("sample", new VehicleSession.SignalListener() {
                public void onSignal(SignalReading<?> reading) {
                    Integer value = (Integer) reading.getValue();
                    if (value == null) {
                        entered.countDown();
                        try { release.await(5, TimeUnit.SECONDS); }
                        catch (InterruptedException failure) { Thread.currentThread().interrupt(); }
                    }
                    events.add(value);
                    received.countDown();
                }
            });
            check(entered.await(5, TimeUnit.SECONDS));
            session.acceptSignal(SignalReading.available("sample", 1, null, null, "source", 9), false);
            session.acceptSignal(SignalReading.available("sample", 2, null, null, "source", 10), false);
            check(events.isEmpty());
            release.countDown();
            check(received.await(5, TimeUnit.SECONDS));
            check(events.equals(Arrays.<Integer>asList(null, 1, 2)));
        } finally {
            release.countDown();
            session.close();
        }
    }
}
