package org.jsapi.integration.telemetry;

import java.util.ArrayList;
import java.util.List;
import org.jsapi.plugin.VehicleType;
import org.jsapi.plugin.VehicleSession;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;

public final class TelemetryInputReplayTest {
    private static byte[] fuelFrame(int value) {
        byte[] result = new byte[264];
        int[] prefix = {255,11,142,1,139,199,1,0,199,1,0,0x22,6};
        for (int i = 0; i < prefix.length; i++) result[i] = (byte) prefix[i];
        result[13] = (byte) value; result[14] = (byte) (value >>> 8);
        for (int i = 0; i < 263; i++) result[263] ^= result[i];
        return result;
    }
    private static byte[] frame(int function, byte[] data) {
        byte[] result = new byte[264];
        int[] prefix = {255,11,142,1,139,199,1,0,199,1,0,function,data.length};
        for (int i = 0; i < prefix.length; i++) result[i] = (byte) prefix[i];
        System.arraycopy(data, 0, result, prefix.length, data.length);
        for (int i = 0; i < 263; i++) result[263] ^= result[i];
        return result;
    }
    /** A session fed the way JsApi feeds it, with the signal IDs that got a value or were declared unavailable. */
    private static final class Feed {
        final long[] now = {1000};
        final VehicleSession session;
        final TelemetryInput input;
        final java.util.Set<String> ids = new java.util.TreeSet<String>(), touched = new java.util.TreeSet<String>();
        Feed(VehicleType type) {
            session = new VehicleSession(type, VehicleSession.Settings.profileDefaults(false),
                    new VehicleSession.Clock() { public long nowMillis() { return now[0]; } }, false);
            session.setStatus(VehicleSession.Mode.NORMAL, null);
            input = new TelemetryInput(type, new TelemetryInput.StateSink() {
                public void onSignal(String id, Object value, String unit, String source, long at) {
                    ids.add(id); touched.add(id);
                    session.acceptSignal(SignalReading.available(id, value, null, unit, source, at), true);
                }
                public void onUnavailable(String id, String source, long at) {
                    touched.add(id);
                    session.acceptSignal(SignalReading.unavailable(id, source, at, SignalState.NOT_RECEIVED, null, null), true);
                }
            });
        }
        /** Selector and current gear as Dashboard would show them. */
        String shown(int function, int value) {
            now[0] += 10;
            input.onHscanBytes(gearFrame(function, value), now[0]);
            return shown();
        }
        String shown() {
            java.util.Map<String, SignalReading<?>> both = session.getSignals(
                    java.util.Arrays.asList("transmission.selector", "transmission.gear"));
            return both.get("transmission.selector").getValue() + "/" + both.get("transmission.gear").getValue();
        }
    }
    private static void expect(String wanted, String actual, String step) {
        if (!wanted.equals(actual)) throw new AssertionError(step + ": expected " + wanted + ", got " + actual);
    }
    private static void selectorAndGear() {
        Feed feed = new Feed(VehicleType.JS_KR);
        final int selector = 0x1d, current = 0x1e;
        expect("P/null", feed.shown(selector, 0), "park");
        expect("D/null", feed.shown(selector, 5), "drive before a gear");
        expect("D/3", feed.shown(current, 3), "drive gear");
        expect("D/4", feed.shown(current, 4), "gear change");
        expect("M/null", feed.shown(selector, 8), "manual clears the drive gear");
        expect("M/4", feed.shown(current, 4), "manual gear");
        expect("R/null", feed.shown(selector, 7), "reverse");
        expect("D/null", feed.shown(selector, 5), "drive again");
        expect("D/1", feed.shown(current, 1), "first gear");
        long gearAt = feed.now[0];
        expect("D/1", feed.shown(selector, 5), "repeated selector");
        expect("D/1", feed.shown(selector, 5), "selector repeated again");
        if (feed.session.getSignal("transmission.gear").getReceivedAtMillis() != gearAt)
            throw new AssertionError("a selector receipt refreshed the gear");
        feed.now[0] += 1500;
        expect("D/null", feed.shown(selector, 5), "selector without a recent gear");
        expect("D/2", feed.shown(current, 2), "gear after a gap");
        expect("null/null", feed.shown(selector, 3), "unknown selector");
        expect("N/null", feed.shown(selector, 6), "neutral after unknown");
        // Rear view clears the gear at once; the pair time may be older than that clear.
        feed.shown(selector, 5); expect("D/2", feed.shown(current, 2), "before rear view");
        feed.now[0] += 5; feed.input.onRearView(1, feed.now[0]);
        expect("D/null", feed.shown(), "rear view");
        feed.input.onRearView(0, feed.now[0]);
        expect("D/2", feed.shown(selector, 5), "gear after rear view");
        feed.session.close();
    }
    /** A torque built partly from an input older than an invalid sample must not be dropped by the session. */
    private static void valueAfterInvalidSample() {
        Feed feed = new Feed(VehicleType.JS_KR);
        byte[] rpm = {(byte)128, 0x3e, (byte)0x80, (byte)128, 83, 89, (byte)204, (byte)128};
        byte[] later = rpm.clone(); later[4] = 80; // the same reading without the standard torque
        byte[] force = {(byte)128, 0, 0, 64, (byte)128, 0, 0, 0};
        feed.input.onNModeRpm(rpm, ++feed.now[0]);
        long oldest = feed.now[0]; // the standard torque is not sent again
        feed.input.onNModeGforce(force, ++feed.now[0]);
        if (!Float.valueOf(125).equals(feed.session.getSignal("engine.torque").getValue())) throw new AssertionError("torque");
        feed.input.onNModeRpm(new byte[3], ++feed.now[0]);
        if (feed.session.getSignal("engine.torque").getValue() != null) throw new AssertionError("invalid torque");
        feed.input.onNModeRpm(later, ++feed.now[0]);
        SignalReading<?> torque = feed.session.getSignal("engine.torque");
        if (!Float.valueOf(125).equals(torque.getValue()) || torque.getReceivedAtMillis() != oldest)
            throw new AssertionError("torque after an invalid sample " + torque.getValue() + " " + torque.getReceivedAtMillis());
        feed.session.close();
    }
    private static void unitChange() {
        for (VehicleType type : new VehicleType[] {VehicleType.JS_KR, VehicleType.JSN_KR}) {
            Feed feed = new Feed(type);
            feed.input.onNModeUnits(new byte[] {0, 0, 0}, ++feed.now[0]);
            feed.input.onMicomSpeed(100, ++feed.now[0]);
            long received = feed.now[0];
            feed.input.onNModeUnits(new byte[] {1, 0, 0}, ++feed.now[0]);
            SignalReading<?> speed = feed.session.getSignal("vehicle.speed");
            if (Math.abs(((Float) speed.getValue()).floatValue() - 160.9344f) > 0.001f || speed.getReceivedAtMillis() != received)
                throw new AssertionError(type + " unit change " + speed.getValue());
            feed.session.close();
        }
    }
    private static void expectSpeed(Feed feed, float wanted, long receivedAt, boolean assumed, String step) {
        SignalReading<?> speed = feed.session.getSignal("vehicle.speed");
        if (!(speed.getValue() instanceof Float) || Math.abs(((Float) speed.getValue()).floatValue() - wanted) > 0.001f
                || speed.getReceivedAtMillis() != receivedAt || feed.input.isSpeedUnitAssumed() != assumed)
            throw new AssertionError(step + ": " + speed.getValue() + " at " + speed.getReceivedAtMillis());
    }
    /** The vehicle sends the units packet only when it changes, so JS must not wait for one. */
    private static void speedBeforeUnits() {
        Feed feed = new Feed(VehicleType.JS_KR);
        feed.input.onMicomSpeed(100, ++feed.now[0]);
        long received = feed.now[0];
        expectSpeed(feed, 100, received, true, "km/h before units");
        feed.input.onNModeUnits(new byte[] {2, 0x2e, 0x52}, ++feed.now[0]);
        expectSpeed(feed, 100, received, false, "units confirm km/h");
        feed.input.reset();
        feed.input.onMicomSpeed(100, ++feed.now[0]);
        received = feed.now[0];
        expectSpeed(feed, 100, received, true, "km/h after reset");
        feed.input.onNModeUnits(new byte[] {3, 0x2e, 0x52}, ++feed.now[0]);
        expectSpeed(feed, 160.9344f, received, false, "first units replace the assumed number");
        feed.input.reset();
        feed.input.onMicomSpeed(100, ++feed.now[0]);
        expectSpeed(feed, 160.9344f, feed.now[0], true, "last unit after reset");
        // A malformed packet means the unit may have changed, so nothing is assumed after it.
        feed.input.onNModeUnits(new byte[] {2, 0}, ++feed.now[0]);
        feed.input.onMicomSpeed(100, ++feed.now[0]);
        if (feed.session.getSignal("vehicle.speed").getValue() != null || feed.input.isSpeedUnitAssumed())
            throw new AssertionError("malformed units kept a speed");
        feed.input.onNModeUnits(new byte[] {2, 0x2e, 0x52}, ++feed.now[0]);
        feed.input.onMicomSpeed(511, ++feed.now[0]);
        if (feed.session.getSignal("vehicle.speed").getValue() != null) throw new AssertionError("invalid raw speed");
        feed.session.close();
        for (VehicleType type : new VehicleType[] {VehicleType.PD_KR, VehicleType.JSN_KR}) {
            Feed other = new Feed(type);
            other.input.onMicomSpeed(100, ++other.now[0]);
            if (other.session.getSignal("vehicle.speed").getValue() != null || other.input.isSpeedUnitAssumed())
                throw new AssertionError(type + " assumed a unit");
            other.session.close();
        }
    }
    private static void expect(Feed feed, String id, Object wanted, String step) {
        Object value = feed.session.getSignal(id).getValue();
        if (wanted == null ? value != null : !wanted.equals(value)) throw new AssertionError(step + ": " + id + "=" + value);
    }
    /** Synthetic records in the layouts of CGW1, TCS13, CLU12 and ESP12. */
    private static void bodySignals() {
        Feed feed = new Feed(VehicleType.JS_KR);
        byte[] gateway = new byte[8];
        String left = "body.turn_signal.left", right = "body.turn_signal.right", parking = "body.parking_brake";
        gateway[7] = 0x10;
        feed.input.onHscanBytes(frame(1, gateway), ++feed.now[0]);
        expect(feed, left, false, "rest"); expect(feed, right, false, "rest"); expect(feed, parking, true, "parked");
        // Flashing at 0.7 s must read as one steady signal, and stop a second after the last flash.
        gateway[7] = 0;
        for (int i = 0; i < 20; i++) {
            gateway[2] = (byte) (i % 2 == 0 ? 8 : 0);
            feed.now[0] += 350; feed.input.onHscanBytes(frame(1, gateway), feed.now[0]);
            expect(feed, left, true, "left flash " + i); expect(feed, right, false, "left flash " + i);
        }
        expect(feed, parking, false, "released");
        feed.now[0] += 649; feed.input.onHscanBytes(frame(1, gateway), feed.now[0]);
        expect(feed, left, true, "just before the hold ends");
        feed.now[0] += 1; feed.input.onHscanBytes(frame(1, gateway), feed.now[0]);
        expect(feed, left, false, "hold over");
        gateway[7] = 0x40;
        feed.input.onHscanBytes(frame(1, gateway), ++feed.now[0]);
        expect(feed, right, true, "right"); expect(feed, left, false, "right");
        feed.input.disconnectHscan(); gateway[7] = 0;
        feed.input.onHscanBytes(frame(1, gateway), ++feed.now[0]);
        expect(feed, right, false, "a lost connection forgets the flash");
        gateway[2] = 0x18; gateway[7] = (byte) 0xb0;
        feed.input.onHscanBytes(frame(1, gateway), ++feed.now[0]);
        expect(feed, left, null, "unknown code"); expect(feed, right, null, "unknown code"); expect(feed, parking, null, "unknown code");

        byte[] brake = new byte[8]; brake[7] = 0x10;
        feed.input.onHscanBytes(frame(0x1b, brake), ++feed.now[0]); expect(feed, "driver.brake_pedal", true, "pressed");
        brake[7] = (byte) 0xef;
        feed.input.onHscanBytes(frame(0x1b, brake), ++feed.now[0]); expect(feed, "driver.brake_pedal", false, "released");

        feed.input.onHscanBytes(frame(3, new byte[] {0x40, (byte) 0xe2, 1, (byte) 0xff}), ++feed.now[0]);
        expect(feed, "vehicle.odometer", 12345.6f, "odometer");
        feed.input.onHscanBytes(frame(3, new byte[] {-1, -1, -1, 0}), ++feed.now[0]); expect(feed, "vehicle.odometer", null, "no odometer");

        byte[] motion = new byte[8];
        int[] raws = {4095, 5095, 3095}; float[] shown = {0, -10, 10};
        for (int i = 0; i < raws.length; i++) {
            motion[5] = (byte) raws[i]; motion[6] = (byte) (raws[i] >> 8);
            feed.input.onHscanBytes(frame(0x13, motion), ++feed.now[0]); expect(feed, "chassis.yaw_rate", shown[i], "yaw");
        }
        motion[6] |= 0x20;
        feed.input.onHscanBytes(frame(0x13, motion), ++feed.now[0]); expect(feed, "chassis.yaw_rate", null, "yaw sensor flag");
        feed.session.close();
        for (VehicleType type : new VehicleType[] {VehicleType.PD_KR, VehicleType.JSN_KR}) {
            Feed other = new Feed(type);
            other.input.onHscanBytes(frame(3, new byte[] {1, 0, 0, 0}), ++other.now[0]);
            other.input.onHscanBytes(frame(0x13, new byte[8]), ++other.now[0]);
            for (String id : org.jsapi.integration.telemetry.js.JsBodySignals.IDS)
                if (other.touched.contains(id) || TelemetryInput.hscanSignalIds(type).contains(id)) throw new AssertionError(type + " " + id);
            other.session.close();
        }
    }
    private static void batterySensor() {
        Feed feed = new Feed(VehicleType.JS_KR);
        String soc = "electrical.battery_soc", current = "experimental.battery_current", temperature = "experimental.battery_temperature";
        // 5 A in, 60 %, 20.0 C; the health and starting-voltage bytes carry no information.
        byte[] data = {(byte) 0xb0, (byte) 0x81, 60, 0, 0, 30, -1, -1};
        feed.input.onHscanBytes(frame(0, data), ++feed.now[0]);
        expect(feed, soc, 60f, "no information"); expect(feed, current, 5f, "no information"); expect(feed, temperature, 20f, "no information");
        for (int[] flags : new int[][] {{0x80, 0}, {0, 0x80}, {0xff, 0x80}, {0x80, 0xff}, {0xff, 0}}) {
            data[6] = (byte) flags[0]; data[7] = (byte) flags[1];
            feed.input.onHscanBytes(frame(0, data), ++feed.now[0]);
            for (String id : new String[] {soc, current, temperature}) expect(feed, id, null, "sensor fault " + flags[0] + " " + flags[1]);
        }
        data[6] = 90; data[7] = 100;
        feed.input.onHscanBytes(frame(0, data), ++feed.now[0]);
        expect(feed, soc, 60f, "healthy sensor"); expect(feed, current, 5f, "healthy sensor");
        java.util.Arrays.fill(data, (byte) 255);
        feed.input.onHscanBytes(frame(0, data), ++feed.now[0]);
        for (String id : new String[] {soc, current, temperature}) expect(feed, id, null, "empty record");
        feed.session.close();
    }
    /** HSCAN stands in for the outside temperature until the first units packet, and never afterwards. */
    private static void ambientBeforeUnits() {
        Feed feed = new Feed(VehicleType.JS_KR);
        byte[] climate = new byte[8]; climate[3] = 91;
        feed.input.onHscanBytes(frame(0x14, climate), ++feed.now[0]);
        SignalReading<?> ambient = feed.session.getSignal("environment.ambient_temperature");
        if (!Float.valueOf(5.5f).equals(ambient.getValue()) || !"climate.ambient".equals(ambient.getSourceId()))
            throw new AssertionError("ambient before units " + ambient.getValue() + " " + ambient.getSourceId());
        feed.input.onNModeUnits(new byte[] {2, 0x2e, 0x52}, ++feed.now[0]);
        climate[3] = 100;
        feed.input.onHscanBytes(frame(0x14, climate), ++feed.now[0]);
        ambient = feed.session.getSignal("environment.ambient_temperature");
        if (!Float.valueOf(6).equals(ambient.getValue()) || !"nmode".equals(ambient.getSourceId()))
            throw new AssertionError("ambient after units " + ambient.getValue() + " " + ambient.getSourceId());
        feed.input.onNModeUnits(new byte[] {2, (byte) 200, 0x52}, ++feed.now[0]);
        if (feed.session.getSignal("environment.ambient_temperature").getValue() != null)
            throw new AssertionError("the stand-in came back after an invalid units packet");
        feed.input.reset(); climate[3] = (byte) 255;
        feed.input.onHscanBytes(frame(0x14, climate), ++feed.now[0]);
        if (feed.session.getSignal("environment.ambient_temperature").getValue() != null) throw new AssertionError("no sensor");
        feed.session.close();
    }
    private static byte[] clusterSpeed(int halfKmh, int unit) {
        return frame(2, new byte[] {0, (byte) halfKmh, (byte) (0x94 | unit << 1 | halfKmh >>> 8), 0x20});
    }
    private static void expectSource(Feed feed, float wanted, String source, String step) {
        SignalReading<?> speed = feed.session.getSignal("vehicle.speed");
        if (!Float.valueOf(wanted).equals(speed.getValue()) || !source.equals(speed.getSourceId()))
            throw new AssertionError(step + ": " + speed.getValue() + " from " + speed.getSourceId());
    }
    /** MICOM only speaks when the number changes; the cluster record keeps a steady speed and a stop current. */
    private static void clusterSpeedWhileMicomIsQuiet() {
        Feed feed = new Feed(VehicleType.JS_KR);
        feed.input.onHscanBytes(clusterSpeed(0, 0), ++feed.now[0]);
        expectSource(feed, 0, "cluster.speed", "standing before any MICOM speed");
        feed.input.onMicomSpeed(64, ++feed.now[0]);
        feed.now[0] += 500; feed.input.onHscanBytes(clusterSpeed(140, 0), feed.now[0]);
        expectSource(feed, 64, "micom", "recent MICOM speed wins");
        for (int i = 0; i < 50; i++) { feed.now[0] += 500; feed.input.onHscanBytes(clusterSpeed(127, 0), feed.now[0]); }
        expectSource(feed, 64, "cluster.speed", "steady speed keeps the MICOM number");
        feed.input.onNModeUnits(new byte[] {2, 0x2e, 0x52}, ++feed.now[0]);
        expectSource(feed, 64, "cluster.speed", "units leave it alone");
        feed.input.onMicomSpeed(63, ++feed.now[0]);
        expectSource(feed, 63, "micom", "a new MICOM speed wins at once");
        feed.now[0] += 1000; feed.input.onHscanBytes(clusterSpeed(3, 0), feed.now[0]);
        expectSource(feed, 1.5f, "cluster.speed", "contradicted MICOM speed");
        feed.now[0] += 100; feed.input.onHscanBytes(clusterSpeed(125, 0), feed.now[0]);
        expectSource(feed, 62.5f, "cluster.speed", "a contradicted number does not come back");
        feed.input.onMicomSpeed(1, ++feed.now[0]);
        feed.now[0] += 1000; feed.input.onHscanBytes(clusterSpeed(0, 0), feed.now[0]);
        expectSource(feed, 0, "cluster.speed", "standing still reads zero");
        // Nothing is taken from an invalid, short or mph record.
        feed.now[0] += 2000;
        feed.input.onHscanBytes(clusterSpeed(511, 0), feed.now[0]);
        feed.input.onHscanBytes(clusterSpeed(80, 1), feed.now[0]);
        feed.input.onHscanBytes(frame(2, new byte[] {0, 80, 0, 0, 0}), feed.now[0]);
        if (feed.session.getSignal("vehicle.speed").getState() != SignalState.STALE) throw new AssertionError("unusable record");
        feed.input.reset();
        feed.input.onHscanBytes(clusterSpeed(127, 0), ++feed.now[0]);
        expectSource(feed, 63.5f, "cluster.speed", "no MICOM number survives a reset");
        feed.session.close();
        for (VehicleType type : new VehicleType[] {VehicleType.PD_KR, VehicleType.JSN_KR}) {
            Feed other = new Feed(type);
            other.input.onHscanBytes(clusterSpeed(80, 0), ++other.now[0]);
            if ("cluster.speed".equals(other.session.getSignal("vehicle.speed").getSourceId()))
                throw new AssertionError(type + " used the JS rule");
            other.session.close();
        }
    }
    /** Fuel economy summed with a wrongly assumed unit starts over. */
    private static void fuelAfterWrongUnit() {
        Feed feed = new Feed(VehicleType.JS_KR);
        for (int i = 0; i < 25; i++) {
            feed.now[0] += 1000;
            feed.input.onMicomSpeed(100, feed.now[0]);
            feed.input.onHscanBytes(fuelFrame(50), feed.now[0]);
        }
        float assumed = ((Float) feed.session.getSignal("experimental.fuel_economy").getValue()).floatValue();
        feed.input.onNModeUnits(new byte[] {1, 0, 0}, ++feed.now[0]);
        if (feed.session.getSignal("experimental.fuel_economy").getValue() != null) throw new AssertionError("old fuel economy");
        for (int i = 0; i < 25; i++) {
            feed.now[0] += 1000;
            feed.input.onMicomSpeed(100, feed.now[0]);
            feed.input.onHscanBytes(fuelFrame(50), feed.now[0]);
        }
        float known = ((Float) feed.session.getSignal("experimental.fuel_economy").getValue()).floatValue();
        if (Math.abs(known / assumed - 1.609344f) > 0.001f) throw new AssertionError("fuel economy " + assumed + " " + known);
        feed.session.close();
    }
    private static void unknownDriveMode() {
        Feed feed = new Feed(VehicleType.JS_KR);
        byte[] data = new byte[8]; data[5] = 0x30;
        feed.input.onHscanBytes(frame(4, data), ++feed.now[0]);
        if (!"SPORT".equals(feed.session.getSignal("drive.mode").getValue())) throw new AssertionError("sport");
        data[5] = (byte) 0xf0;
        feed.input.onHscanBytes(frame(4, data), ++feed.now[0]);
        if (feed.session.getSignal("drive.mode").getValue() != null) throw new AssertionError("unknown mode kept the old one");
        if (!"SPORT".equals(feed.session.getLastValid("drive.mode").getValue())) throw new AssertionError("last valid mode");
        feed.session.close();
    }
    /** The API value is what a screen shows; the vehicle's raw sign is opposite. */
    private static void steeringSign() {
        Feed feed = new Feed(VehicleType.JS_KR);
        byte[] packet = new byte[40];
        for (int angle : new int[] {0, 123, -123}) {
            packet[20] = (byte) (angle >>> 8); packet[21] = (byte) angle;
            feed.input.onNModeAdditional(packet, ++feed.now[0]);
            float shown = ((Float) feed.session.getSignal("chassis.steering_angle").getValue()).floatValue();
            if (Math.abs(shown + angle * 0.1f) > 0.001f || Float.compare(shown, -0f) == 0)
                throw new AssertionError("steering " + angle + " shown as " + shown);
        }
        feed.session.close();
    }
    /** Whatever value a source delivers, its signal is in that source's candidate list, and every listed signal has an input. */
    private static void emittedSignalsAreListed() {
        for (VehicleType type : VehicleType.values()) {
            Feed hscan = new Feed(type), nmode = new Feed(type);
            for (int fill : new int[] {0, 1, 16, 50, 85, 128, 255}) {
                byte[] data = new byte[8], packet = new byte[40];
                java.util.Arrays.fill(data, (byte) fill); java.util.Arrays.fill(packet, (byte) fill);
                for (int function = 0; function < 256; function++) for (int length = 4; length <= 8; length++)
                    hscan.input.onHscanBytes(frame(function, java.util.Arrays.copyOf(data, length)), ++hscan.now[0]);
                nmode.input.onNModeRpm(data, ++nmode.now[0]); nmode.input.onNModeGforce(data, nmode.now[0]);
                nmode.input.onNModeTemperatures(new byte[] {(byte) fill, (byte) fill}, nmode.now[0]);
                nmode.input.onNModeWheels(data, nmode.now[0]); nmode.input.onNModeAdditional(packet, nmode.now[0]);
                if (type != VehicleType.PD_KR) nmode.input.onNModeUnits(new byte[] {0, 0, (byte) fill}, nmode.now[0]);
            }
            java.util.Set<String> extraH = new java.util.TreeSet<String>(hscan.ids); extraH.removeAll(TelemetryInput.hscanSignalIds(type));
            java.util.Set<String> extraN = new java.util.TreeSet<String>(nmode.ids); extraN.removeAll(TelemetryInput.nmodeSignalIds(type));
            if (!extraH.isEmpty() || !extraN.isEmpty()) throw new AssertionError(type + " unlisted: N-mode " + extraN + ", HSCAN " + extraH);
            java.util.Set<String> unusedN = new java.util.TreeSet<String>(TelemetryInput.nmodeSignalIds(type)); unusedN.removeAll(nmode.touched);
            java.util.Set<String> unusedH = new java.util.TreeSet<String>(TelemetryInput.hscanSignalIds(type)); unusedH.removeAll(hscan.touched);
            if (!unusedN.isEmpty() || !unusedH.isEmpty()) throw new AssertionError(type + " never delivered: N-mode " + unusedN + ", HSCAN " + unusedH);
        }
    }
    private static byte[] gearFrame(int function, int value) {
        byte[] result = new byte[264];
        int[] prefix = {255,11,142,1,139,199,1,0,199,1,0,function,8,0,value};
        for (int i = 0; i < prefix.length; i++) result[i] = (byte) prefix[i];
        for (int i = 0; i < 263; i++) result[263] ^= result[i];
        return result;
    }
    private static void invalidValues(final VehicleType type) {
        final long[] now = {10};
        final VehicleSession session = new VehicleSession(type, VehicleSession.Settings.profileDefaults(false),
                new VehicleSession.Clock() { public long nowMillis() { return now[0]; } }, false);
        session.setStatus(VehicleSession.Mode.NORMAL, null);
        TelemetryInput input = new TelemetryInput(type, new TelemetryInput.StateSink() {
            public void onSignal(String id, Object value, String unit, String source, long at) {
                session.acceptSignal(SignalReading.available(id, value, null, unit, source, at), true);
            }
            public void onUnavailable(String id, String source, long at) {
                session.acceptSignal(SignalReading.unavailable(id, source, at, SignalState.NOT_RECEIVED, null, null), true);
            }
        });
        String id = "engine.coolant_temperature";
        input.onNModeTemperatures(new byte[] {80, 80}, now[0]);
        if (!Float.valueOf(12).equals(session.getSignal(id).getValue())) throw new AssertionError(type + " initial");
        now[0]++;
        input.onNModeTemperatures(new byte[] {80, (byte)255}, now[0]);
        if (session.getSignal(id).getValue() != null || session.getSignal(id).getState() != SignalState.NOT_RECEIVED)
            throw new AssertionError(type + " invalid current");
        if (!Float.valueOf(12).equals(session.getLastValid(id).getValue())) throw new AssertionError(type + " last valid");
        now[0]++;
        input.onNModeTemperatures(new byte[] {80, 64}, now[0]);
        if (!Float.valueOf(0).equals(session.getSignal(id).getValue())) throw new AssertionError(type + " zero recovery");
        session.acceptSignal(SignalReading.available("test.boolean", Boolean.FALSE, null, "", "fake", now[0]), true);
        if (!Boolean.FALSE.equals(session.getSignal("test.boolean").getValue())) throw new AssertionError(type + " false");
        session.close();
    }
    private static void invalidSpeedUnits(final VehicleType type) {
        final long[] now = {100};
        final VehicleSession session = new VehicleSession(type, VehicleSession.Settings.profileDefaults(false),
                new VehicleSession.Clock() { public long nowMillis() { return now[0]; } }, false);
        session.setStatus(VehicleSession.Mode.NORMAL, null);
        final int[] speedSignals = {0};
        final List<String> unavailable = new ArrayList<String>();
        TelemetryInput input = new TelemetryInput(type, new TelemetryInput.StateSink() {
            public void onSignal(String id, Object value, String unit, String source, long at) {
                if (id.equals("vehicle.speed")) speedSignals[0]++;
                session.acceptSignal(SignalReading.available(id, value, null, unit, source, at), true);
            }
            public void onUnavailable(String id, String source, long at) {
                if (id.equals("vehicle.speed")) unavailable.add(source + ":" + at);
                session.acceptSignal(SignalReading.unavailable(id, source, at, SignalState.NOT_RECEIVED, null, null), true);
            }
        });
        input.onNModeUnits(new byte[] {0, 0, 0}, now[0]);
        input.onMicomSpeed(42, now[0]);
        if (!Float.valueOf(42).equals(session.getSignal("vehicle.speed").getValue()))
            throw new AssertionError(type + " initial speed");
        int initialSpeedSignals = speedSignals[0];
        now[0]++;
        input.onNModeUnits(new byte[] {0, 0, 0}, now[0]);
        if (speedSignals[0] != initialSpeedSignals || !Float.valueOf(42).equals(session.getSignal("vehicle.speed").getValue()))
            throw new AssertionError(type + " unchanged valid units emitted speed");
        now[0]++;
        input.onNModeUnits(new byte[] {0, 0}, now[0]);
        if (session.getSignal("vehicle.speed").getValue() != null ||
                session.getSignal("vehicle.speed").getState() != SignalState.NOT_RECEIVED)
            throw new AssertionError(type + " invalid units did not clear current speed");
        if (!Float.valueOf(42).equals(session.getLastValid("vehicle.speed").getValue()))
            throw new AssertionError(type + " invalid units changed last valid speed");
        String expectedSource = type == VehicleType.PD_KR ? "hscan" : "micom";
        if (!unavailable.contains(expectedSource + ":" + now[0]))
            throw new AssertionError(type + " unavailable provenance/time: " + unavailable);
        now[0]++;
        input.onNModeUnits(new byte[] {0, 0, 0}, now[0]);
        input.onMicomSpeed(43, now[0]);
        if (!Float.valueOf(43).equals(session.getSignal("vehicle.speed").getValue()))
            throw new AssertionError(type + " speed recovery");
        if (!Float.valueOf(43).equals(session.getLastValid("vehicle.speed").getValue()))
            throw new AssertionError(type + " recovery last valid speed");
        session.close();
    }
    public static void main(String[] args) {
        invalidValues(VehicleType.PD_KR);
        invalidValues(VehicleType.JSN_KR);
        invalidValues(VehicleType.JS_KR);
        invalidSpeedUnits(VehicleType.JS_KR);
        invalidSpeedUnits(VehicleType.JSN_KR);
        final List<String> signals = new ArrayList<String>();
        final int[] raw = {0};
        TelemetryInput input = new TelemetryInput(VehicleType.JS_KR, new TelemetryInput.Sink() {
            public void onSignal(String id, Object value, String unit, String source, long at) { signals.add(id + ":" + value + ":" + source + ":" + at); }
        });
        input.setRawSink(new TelemetryInput.RawSink() { public void onRecord(int f, byte[] b, long t) { raw[0]++; } });
        byte[] frame = new byte[264];
        int[] header = {255,11,142,1,139,199,1,0,199,1,0,4,8};
        for (int i = 0; i < header.length; i++) frame[i] = (byte) header[i];
        frame[18] = 0x30;
        for (int i = 0; i < 263; i++) frame[263] ^= frame[i];
        input.onHscanBytes(java.util.Arrays.copyOfRange(frame, 0, 100), 10);
        if (raw[0] != 0) throw new AssertionError("partial frame emitted");
        // Independent callbacks can be scheduled ahead of a previously timestamped socket chunk.
        input.onMicomSpeed(5, 20);
        input.onHscanBytes(java.util.Arrays.copyOfRange(frame, 100, 264), 11);
        if (raw[0] != 1 || !signals.contains("drive.mode:SPORT:hscan:11")) throw new AssertionError(signals.toString());
        int n = signals.size(); frame[50] ^= 1; input.onHscanBytes(frame, 12);
        if (raw[0] != 1 || signals.size() != n) throw new AssertionError("bad checksum emitted");
        frame[50] ^= 1; input.onHscanBytes(frame, 9);
        if (raw[0] != 1) throw new AssertionError("out of order emitted");
        input.reset(); input.onHscanBytes(frame, 1);
        if (raw[0] != 2) throw new AssertionError("reset failed");
        input.reset(); signals.clear();
        byte[] pt = {(byte)128, 0x3e, (byte)0x80, (byte)128, 83, 89, (byte)204, (byte)128};
        byte[] gf = {(byte)128, 0, 0, 64, (byte)128, 0, 0, 0};
        input.onNModeRpm(pt, 20);
        input.onNModeGforce(gf, 30);
        boolean found = false;
        for (String signal : signals) if (signal.startsWith("engine.torque:125.0:derived:20")) found = true;
        if (!found) throw new AssertionError("derived provenance/time: " + signals);
        if (!TelemetryInput.hscanSignalIds(VehicleType.PD_KR).contains("engine.rpm") ||
            TelemetryInput.hscanSignalIds(VehicleType.JS_KR).contains("engine.rpm")) throw new AssertionError("profile capabilities");
        final List<String> fuel = new ArrayList<String>();
        TelemetryInput fuelInput = new TelemetryInput(VehicleType.JS_KR, new TelemetryInput.StateSink() {
            public void onSignal(String id, Object value, String unit, String source, long at) {
                if (id.equals("experimental.fuel_economy")) fuel.add(value + ":" + unit + ":" + at);
            }
            public void onUnavailable(String id, String source, long at) { fuel.add("invalid:" + at); }
        });
        fuelInput.onNModeUnits(new byte[] {0,0,0}, 1000);
        fuelInput.onMicomSpeed(0, 1000);
        fuelInput.onHscanBytes(fuelFrame(50), 1000);
        fuelInput.onMicomSpeed(0, 2000);
        fuelInput.onHscanBytes(fuelFrame(50), 2000);
        for (String entry : fuel) if (!entry.startsWith("invalid:")) throw new AssertionError("fuel economy while standing: " + fuel);
        for (int at = 3000; at <= 28000; at += 1000) {
            fuelInput.onMicomSpeed(100, at);
            fuelInput.onHscanBytes(fuelFrame(50), at);
        }
        if (!fuel.get(fuel.size() - 1).endsWith(":km/L:28000")) throw new AssertionError("fuel economy: " + fuel);
        fuelInput.onHscanBytes(fuelFrame(65535), 28100);
        if (!fuel.contains("invalid:28100")) throw new AssertionError("invalid fuel input: " + fuel);
        if (TelemetryInput.hscanSignalIds(VehicleType.PD_KR).contains("experimental.fuel_economy") ||
            TelemetryInput.hscanSignalIds(VehicleType.JSN_KR).contains("experimental.fuel_economy")) throw new AssertionError("fuel profile");
        final List<String> gear = new ArrayList<String>();
        TelemetryInput rear = new TelemetryInput(VehicleType.JS_KR, new TelemetryInput.StateSink() {
            public void onSignal(String id, Object value, String unit, String source, long at) {
                if (id.equals("transmission.gear")) gear.add(value + ":" + source + ":" + at);
            }
            public void onUnavailable(String id, String source, long at) {
                if (id.equals("transmission.gear")) gear.add("invalid:" + source + ":" + at);
            }
        });
        byte[] additional = new byte[19]; additional[4] = 2;
        rear.onNModeAdditional(additional, 10);
        rear.onRearView(1, 11);
        rear.onNModeAdditional(additional, 12);
        rear.onRearView(0, 13);
        rear.onNModeAdditional(additional, 14);
        if (!gear.contains("2:nmode:10") || !gear.contains("invalid:nmode:11") ||
            !gear.contains("invalid:nmode:12") || !gear.contains("2:nmode:14"))
            throw new AssertionError("rear view gear invalidation: " + gear);
        rear.onRearView(1, 20);
        rear.reset();
        rear.onNModeAdditional(additional, 21);
        if (!gear.contains("invalid:nmode:21")) throw new AssertionError("rear view lost on reset: " + gear);
        rear.onRearView(0, 22);
        rear.onNModeAdditional(additional, 23);
        if (!gear.contains("2:nmode:23")) throw new AssertionError("rear view did not clear: " + gear);
        rear.onHscanBytes(gearFrame(0x1d, 0), 24);
        if (!gear.contains("invalid:nmode:24") || !gear.contains("invalid:hscan:24"))
            throw new AssertionError("P did not invalidate both sources: " + gear);
        if (!"UNKNOWN".equals(rear.transmissionType(0, 24)) || !"MANUAL".equals(rear.transmissionType(2, 24)) || !"DCT".equals(rear.transmissionType(1, 24)))
            throw new AssertionError("explicit transmission selection");
        rear.onHscanBytes(gearFrame(0x1d, 8), 25);
        if (!"DCT".equals(rear.transmissionType(0, 25)) || !"MANUAL".equals(rear.transmissionType(2, 25)))
            throw new AssertionError("transmission inference or priority");
        selectorAndGear();
        valueAfterInvalidSample();
        unitChange();
        speedBeforeUnits();
        clusterSpeedWhileMicomIsQuiet();
        ambientBeforeUnits();
        bodySignals();
        batterySensor();
        fuelAfterWrongUnit();
        unknownDriveMode();
        steeringSign();
        emittedSignalsAreListed();
        DctControllerTest.run();
        org.jsapi.integration.plugin.JsApiLifecycleTest.run();
        System.out.println("PASS synthetic telemetry bridge replay");
    }
}
