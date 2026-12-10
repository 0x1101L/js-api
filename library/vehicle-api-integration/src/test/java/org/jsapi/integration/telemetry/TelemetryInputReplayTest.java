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
        if (!fuel.contains("0.0:km/L:2000")) throw new AssertionError("zero fuel economy: " + fuel);
        fuelInput.onHscanBytes(fuelFrame(65535), 2100);
        if (!fuel.contains("invalid:2100")) throw new AssertionError("invalid fuel input: " + fuel);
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
        DctControllerTest.run();
        org.jsapi.integration.plugin.JsApiLifecycleTest.run();
        System.out.println("PASS synthetic telemetry bridge replay");
    }
}
