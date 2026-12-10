package org.jsapi.integration.trace;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import org.jsapi.integration.telemetry.TelemetryInput;
import org.jsapi.plugin.VehicleType;

/** Synthetic traces only; no recorded vehicle data. */
public final class TraceReplayTest {
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }

    private static byte[] frame(int... body) {
        byte[] result = new byte[264];
        int[] prefix = {255, 11, 142, 1, 139, 199, 1, 0};
        for (int i = 0; i < prefix.length; i++) result[i] = (byte) prefix[i];
        for (int i = 0; i < body.length; i++) result[8 + i] = (byte) body[i];
        for (int i = 0; i < 263; i++) result[263] ^= result[i];
        return result;
    }
    private static byte[] fuel(int value) { return frame(0xc7, 1, 0, 0x22, 6, value & 255, value >>> 8); }
    private static byte[] mode() { return frame(0xc7, 1, 0, 4, 8, 0, 0, 0, 0, 0, 0x30); }
    private static byte[] slice(byte[] data, int from, int to) { return java.util.Arrays.copyOfRange(data, from, to); }

    private static final class Recording {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final TraceDriver driver;
        final TraceWriter writer;
        Recording(VehicleType type, TraceWriter.Limits limits) throws IOException {
            Map<String, Object> header = new LinkedHashMap<String, Object>();
            header.put("profile", type.name());
            driver = new TraceDriver(type);
            writer = new TraceWriter(bytes, header, limits);
        }
        List<Map<String, Object>> add(long t, String path, String id, byte[] data, Object value) throws IOException {
            return add(TraceDriver.input(t, path, id, data, value, null));
        }
        List<Map<String, Object>> add(Map<String, Object> input) throws IOException {
            List<Map<String, Object>> results = driver.apply(input);
            writer.offer(input, results);
            writer.drain();
            return results;
        }
        byte[] finish() throws IOException {
            writer.finish("USER_STOP", 100000, true);
            return bytes.toByteArray();
        }
    }

    private static TraceReader.Trace read(byte[] data) throws IOException {
        return TraceReader.read(new ByteArrayInputStream(data));
    }

    /** The decoder cases of TelemetryInputReplayTest, shifted by an arbitrary time base. */
    private static byte[] scenario(long base) throws IOException {
        Recording r = new Recording(VehicleType.JS_KR, TraceWriter.Limits.defaults());
        r.add(base + 10, "hscan", "chunk", slice(mode(), 0, 100), null);
        r.add(base + 20, "micom", "speed", null, Integer.valueOf(5));
        r.add(base + 11, "hscan", "chunk", slice(mode(), 100, 264), null);
        byte[] bad = mode(); bad[50] ^= 1;
        r.add(base + 12, "hscan", "chunk", bad, null);
        r.add(base + 9, "hscan", "chunk", mode(), null);
        r.add(base + 13, "ctl", "reset", null, null);
        r.add(base + 14, "hscan", "chunk", frame(0x11), null);
        r.add(base + 15, "hscan", "chunk", frame(0xc7, 85), null);
        r.add(base + 16, "hscan", "chunk", frame(0xc7, 1, 0, 4, 9), null);
        r.add(base + 17, "hscan", "chunk", frame(0xc7, 0, 0, 1), null);
        r.add(base + 18, "hscan", "chunk", frame(0xc7, 1, 0, 0x55, 1, 7), null);
        r.add(base + 20, "nmode", "rpm", new byte[] {(byte) 128, 0x3e, (byte) 0x80, (byte) 128, 83, 89, (byte) 204, (byte) 128}, null);
        r.add(base + 30, "nmode", "gforce", new byte[] {(byte) 128, 0, 0, 64, (byte) 128, 0, 0, 0}, null);
        r.add(base + 40, "nmode", "temperatures", new byte[] {80, (byte) 255}, null);
        r.add(base + 50, "nmode", "units", new byte[] {0, 0, 0}, null);
        r.add(base + 51, "micom", "speed", null, Integer.valueOf(42));
        r.add(base + 52, "nmode", "units", new byte[] {0, 0}, null);
        r.add(base + 53, "nmode", "wheels", new byte[] {1, 0, 1, 0, 1, 0, 1, 0}, null);
        r.add(base + 1000, "nmode", "units", new byte[] {0, 0, 0}, null);
        r.add(base + 1000, "micom", "speed", null, Integer.valueOf(0));
        r.add(base + 1000, "hscan", "chunk", fuel(50), null);
        r.add(base + 2000, "micom", "speed", null, Integer.valueOf(0));
        r.add(base + 2000, "hscan", "chunk", fuel(50), null);
        r.add(base + 2100, "hscan", "chunk", fuel(65535), null);
        byte[] additional = new byte[19]; additional[4] = 2;
        r.add(base + 2200, "nmode", "additional", additional, null);
        r.add(base + 2201, "oem", "rear_view", null, Integer.valueOf(1));
        r.add(base + 2202, "nmode", "additional", additional, null);
        r.add(base + 2203, "oem", "rear_view", null, Integer.valueOf(0));
        r.add(base + 2204, "hscan", "chunk", frame(0xc7, 1, 0, 0x1d, 8, 0, 0, 0), null);
        r.add(base + 2205, "ctl", "transmission_query", null, Integer.valueOf(0));
        r.add(base + 2206, "ctl", "disconnect_hscan", null, null);
        r.add(TraceDriver.input(base + 2207, "nmode", "units", new byte[] {0, 0, 0}, null, "IGNITION_OFF"));

        r.add(base + 3000, "ctl", "dct_enabled", null, Boolean.TRUE);
        r.add(base + 3000, "ctl", "tick", null, null);
        byte[] request = r.driver.sentDctRequest();
        check(request != null && request.length == 8, "DCT request");
        r.add(base + 3000, "oem", "dct_request", request, null);
        byte[] reply = new byte[36]; reply[0] = 0x62; reply[1] = 1; reply[2] = (byte) 0xa4; reply[33] = 60; reply[35] = 70;
        check(r.add(base + 3100, "oem", "dct_reply", reply, null).size() == 2, "DCT reply results");
        r.add(base + 3200, "ctl", "dct_enabled", null, Boolean.FALSE);
        return r.finish();
    }

    private static String text(byte[] data) throws IOException { return new String(data, "UTF-8"); }

    private static void roundTrip() throws IOException {
        byte[] data = scenario(500000);
        TraceReader.Trace trace = read(data);
        check(trace.complete, "complete");
        TraceReplayer.Report report = TraceReplayer.replay(trace);
        check(report.matches() && report.count(TraceReplayer.Verdict.ORDER_DIFF) == 0
                && report.count(TraceReplayer.Verdict.EXCLUDED) == 0, report.text());
        String all = text(data);
        for (String expected : new String[] {"CHECKSUM", "NO_HEADER", "TYPE_NOT_C7", "COUNT_TOO_LARGE", "RECORD_SIZE",
                "PADDING_NONZERO", "NOT_IN_PROFILE", "OUT_OF_ORDER_TIME", "INVALID_SAMPLE", "UNITS_INVALID", "REAR_VIEW",
                "SELECTOR_PRN", "FUEL_INPUT", "IGNITION_OFF", "drive.mode", "experimental.fuel_economy",
                "transmission.dct_temperature.even"}) check(all.contains(expected), "scenario lacks " + expected);

        ByteArrayOutputStream zipped = new ByteArrayOutputStream();
        GZIPOutputStream gzip = new GZIPOutputStream(zipped);
        gzip.write(data); gzip.close();
        check(TraceReplayer.replay(read(zipped.toByteArray())).matches(), "gzip replay");

        // Moving the time base must not change a single result, so shared copies can start at zero.
        TraceReader.Trace shifted = read(scenario(0));
        List<Map<String, Object>> a = trace.records, b = shifted.records;
        check(a.size() == b.size(), "shift size");
        for (int i = 0; i < a.size(); i++) {
            Map<String, Object> moved = new LinkedHashMap<String, Object>(a.get(i));
            for (String key : new String[] {"t", "at"})
                if (moved.get(key) != null) moved.put(key, Long.valueOf((Long) moved.get(key) - 500000));
            check(moved.equals(b.get(i)), "shift " + moved + " / " + b.get(i));
        }
    }

    private static void differences() throws IOException {
        TraceReader.Trace trace = read(scenario(0));
        check(trace.records.size() > 10, "records");
        List<Map<String, Object>> changed = new ArrayList<Map<String, Object>>();
        boolean done = false;
        for (Map<String, Object> record : trace.records) {
            Map<String, Object> copy = new LinkedHashMap<String, Object>(record);
            if (!done && "drive.mode".equals(copy.get("sig"))) { copy.put("value", "ECO"); done = true; }
            changed.add(copy);
        }
        TraceReplayer.Report report = TraceReplayer.replay(new TraceReader.Trace(trace.header, changed, trace.footer));
        check(report.count(TraceReplayer.Verdict.VALUE_DIFF) == 1 && !report.matches()
                && report.text().contains("drive.mode"), report.text());
    }

    private static void damagedFiles() throws IOException {
        byte[] data = scenario(0);
        byte[] cut = slice(data, 0, data.length - 40);
        TraceReader.Trace trace = read(cut);
        check(trace.footer == null && !trace.complete && TraceReplayer.replay(trace).matches(), "cut trace");
        String all = text(data);
        rejects(all.replace("\"SPORT\"", "\"SPORX\""), "hash mismatch");
        rejects(all.replaceFirst("\"rec\":\"in\"", "\"rec\":\"zz\""), "unknown record");
        rejects(all.replaceFirst("\"seq\":1,", "\"seq\":2,"), "sequence break");
        rejects(all.replaceFirst("\n", "\n{broken\n"), "bad line");
        rejects(all.replaceFirst("\"version\":1", "\"version\":2"), "not a version");
        rejects(all + "x", "data after footer");
    }

    private static void rejects(String data, String reason) throws IOException {
        try { read(data.getBytes("UTF-8")); }
        catch (IOException e) { check(e.getMessage().startsWith(reason), reason + " got " + e.getMessage()); return; }
        throw new AssertionError("accepted " + reason);
    }

    private static void limits() throws IOException {
        // One HSCAN chunk of 264 bytes fits per second; the second one is dropped.
        Recording r = new Recording(VehicleType.JS_KR, new TraceWriter.Limits(1 << 20, 1 << 20, 300, 200));
        r.add(10, "hscan", "chunk", mode(), null);
        r.add(20, "hscan", "chunk", fuel(1), null);
        r.add(1500, "hscan", "chunk", mode(), null);
        r.add(2500, "hscan", "chunk", mode(), null);
        byte[] data = r.finish();
        TraceReader.Trace trace = read(data);
        TraceReplayer.Report report = TraceReplayer.replay(trace);
        check(text(data).contains("\"reason\":\"RATE_LIMIT\"") && report.matches()
                && report.count(TraceReplayer.Verdict.EXCLUDED) > 0 && report.count(TraceReplayer.Verdict.MATCH) > 0, report.text());

        Recording full = new Recording(VehicleType.JS_KR, new TraceWriter.Limits(2000, 1 << 20, 1 << 20, 200));
        for (int i = 1; i <= 8; i++) full.add(i * 10, "hscan", "chunk", mode(), null);
        check(full.writer.isFull(), "size limit");
        trace = read(full.finish());
        check(String.valueOf(trace.footer.get("drops")).contains("SIZE_LIMIT") && TraceReplayer.replay(trace).matches(), "size gap");

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Map<String, Object> header = new LinkedHashMap<String, Object>();
        header.put("profile", "JS_KR");
        TraceWriter queued = new TraceWriter(bytes, header, new TraceWriter.Limits(1 << 20, 700, 1 << 20, 200));
        Map<String, Object> input = TraceDriver.input(1, "micom", "speed", null, Integer.valueOf(1), null);
        int accepted = 0;
        while (queued.offer(input, null)) accepted++;
        queued.finish("USER_STOP", 2, true);
        check(accepted > 0 && text(bytes.toByteArray()).contains("\"reason\":\"QUEUE_FULL\""), "queue gap");
        check(read(bytes.toByteArray()).records.size() == accepted + 1, "queued records plus one gap");
    }

    /** Attaching the observer must leave the decoder's output unchanged. */
    private static void observerIsPassive() {
        final List<String> plain = new ArrayList<String>(), observed = new ArrayList<String>();
        for (final List<String> out : java.util.Arrays.asList(plain, observed)) {
            TelemetryInput input = new TelemetryInput(VehicleType.JS_KR, new TelemetryInput.StateSink() {
                public void onSignal(String id, Object value, String unit, String source, long at) { out.add(id + value + source + at); }
                public void onUnavailable(String id, String source, long at) { out.add("-" + id + source + at); }
            });
            input.setRawSink(new TelemetryInput.RawSink() {
                public void onRecord(int f, byte[] d, long t) { out.add("raw" + f + java.util.Arrays.toString(d)); }
            });
            if (out == observed) input.setObserver(new TelemetryInput.Observer() {
                public void frame(boolean accepted, String reason, int type, int count) { }
                public void discard(int bytes) { }
                public void record(int function, byte[] data, boolean accepted, String reason) {
                    java.util.Arrays.fill(data, (byte) 0);
                }
                public void inputRejected(String reason) { }
                public void unavailableReason(String id, String source, String reason) { }
            });
            input.onMicomSpeed(5, 1);
            input.onHscanBytes(frame(0xc7, 2, 0, 0x55, 1, 7, 4, 8, 0, 0, 0, 0, 0, 0x30), 2);
            input.onHscanBytes(fuel(65535), 3);
        }
        check(!plain.isEmpty() && plain.equals(observed), plain + " / " + observed);
    }

    public static void main(String[] args) throws IOException {
        roundTrip();
        differences();
        damagedFiles();
        limits();
        observerIsPassive();
        System.out.println("PASS synthetic frame trace write, read and replay");
    }
}
