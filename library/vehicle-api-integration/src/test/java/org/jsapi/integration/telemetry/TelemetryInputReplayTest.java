package org.jsapi.integration.telemetry;

import java.util.ArrayList;
import java.util.List;
import org.jsapi.plugin.VehicleType;

public final class TelemetryInputReplayTest {
    public static void main(String[] args) {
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
        System.out.println("PASS synthetic telemetry bridge replay");
    }
}
