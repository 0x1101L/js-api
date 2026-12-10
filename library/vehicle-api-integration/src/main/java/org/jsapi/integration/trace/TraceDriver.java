package org.jsapi.integration.trace;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jsapi.integration.telemetry.DctController;
import org.jsapi.integration.telemetry.DctTransport;
import org.jsapi.integration.telemetry.TelemetryInput;
import org.jsapi.plugin.VehicleType;

/**
 * Feeds input records to the decoder and collects the result records they cause. Capture and
 * replay both go through here, so the two cannot call the decoder differently.
 */
public final class TraceDriver {
    private final TelemetryInput decoder;
    private final DctController dct;
    private final TraceCapture capture = new TraceCapture();
    private DctTransport.Listener dctListener;
    private byte[] dctSent;
    private long now;

    public TraceDriver(VehicleType type) {
        decoder = new TelemetryInput(type, capture);
        decoder.setObserver(capture);
        dct = type != VehicleType.JS_KR ? null : new DctController(new DctTransport() {
            public void register(Listener listener) { dctListener = listener; }
            public void request(byte[] header, byte[] payload) {
                dctSent = new byte[header.length + payload.length];
                System.arraycopy(header, 0, dctSent, 0, header.length);
                System.arraycopy(payload, 0, dctSent, header.length, payload.length);
            }
            public void unregister() { dctListener = null; }
        }, new DctController.Clock() {
            public long now() { return now; }
        }, capture);
    }

    /** An input record. {@code reason} is null for an input handed to the decoder. */
    public static Map<String, Object> input(long t, String path, String id, byte[] bytes, Object value, String reason) {
        Map<String, Object> record = new LinkedHashMap<String, Object>();
        record.put("rec", "in"); record.put("t", Long.valueOf(t));
        record.put("path", path); record.put("id", id);
        record.put("len", Integer.valueOf(bytes == null ? 0 : bytes.length));
        record.put("hex", bytes == null ? "" : TraceHex.encode(bytes));
        if (value != null) record.put("value", value);
        record.put("delivery", reason == null ? "delivered" : "gated");
        if (reason != null) record.put("reason", reason);
        return record;
    }

    /** Drops a partly assembled HSCAN frame, used where the trace has a hole. */
    public void resetFrameAssembly() { decoder.resetFrameAssembly(); }

    /** The request the DCT controller sent during the last {@link #apply}, or null. */
    public byte[] sentDctRequest() { return dctSent == null ? null : dctSent.clone(); }

    /** Runs one input record and returns its result records. Gated and unknown-to-decoder inputs yield none. */
    public synchronized List<Map<String, Object>> apply(Map<String, Object> record) {
        dctSent = null;
        if (!"delivered".equals(record.get("delivery"))) return new ArrayList<Map<String, Object>>();
        now = ((Number) record.get("t")).longValue();
        List<TraceCapture.Event> previous = capture.begin();
        List<TraceCapture.Event> events;
        try { run(record); }
        finally { events = capture.end(previous); }
        return TraceCapture.records(events, now);
    }

    private void run(Map<String, Object> record) {
        String path = (String) record.get("path"), id = (String) record.get("id");
        Object hex = record.get("hex"), value = record.get("value");
        byte[] bytes = TraceHex.decode(hex == null ? "" : (String) hex);
        if ("hscan".equals(path) && "chunk".equals(id)) decoder.onHscanBytes(bytes, now);
        else if ("nmode".equals(path)) nmode(id, bytes);
        else if ("micom".equals(path) && "speed".equals(id)) decoder.onMicomSpeed(number(value), now);
        else if ("oem".equals(path)) {
            if ("rear_view".equals(id)) decoder.onRearView(number(value), now);
            else if ("dct_reply".equals(id)) { if (dctListener != null) dctListener.onReply(bytes); }
            // Ignition, restriction and sent requests are context; their effects arrive as ctl records.
            else if (!"ignition".equals(id) && !"ignition_initial".equals(id)
                    && !"display_restriction".equals(id) && !"dct_request".equals(id)) throw unknown(path, id);
        } else if ("ctl".equals(path)) {
            if ("reset".equals(id)) decoder.reset();
            else if ("disconnect_hscan".equals(id)) decoder.disconnectHscan();
            else if ("transmission_query".equals(id)) {
                String type = decoder.transmissionType(number(value), now);
                capture.value("transmission.type", type);
            } else if ("dct_enabled".equals(id)) { if (dct != null) dct.setEnabled(Boolean.TRUE.equals(value)); }
            else if ("tick".equals(id)) { if (dct != null) dct.tick(); }
            else throw unknown(path, id);
        } else throw unknown(path, id);
    }

    private void nmode(String id, byte[] bytes) {
        if ("rpm".equals(id)) decoder.onNModeRpm(bytes, now);
        else if ("gforce".equals(id)) decoder.onNModeGforce(bytes, now);
        else if ("temperatures".equals(id)) decoder.onNModeTemperatures(bytes, now);
        else if ("units".equals(id)) decoder.onNModeUnits(bytes, now);
        else if ("additional".equals(id)) decoder.onNModeAdditional(bytes, now);
        else if ("wheels".equals(id)) decoder.onNModeWheels(bytes, now);
        else throw unknown("nmode", id);
    }

    private static int number(Object value) {
        if (!(value instanceof Number)) throw new IllegalArgumentException("input value required");
        return ((Number) value).intValue();
    }

    private static IllegalArgumentException unknown(String path, String id) {
        return new IllegalArgumentException("unknown input " + path + "/" + id);
    }
}
