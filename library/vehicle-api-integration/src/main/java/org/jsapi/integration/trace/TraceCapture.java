package org.jsapi.integration.trace;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jsapi.integration.telemetry.DctController;
import org.jsapi.integration.telemetry.TelemetryInput;

/**
 * Diagnostic only, not an app contract. Collects what one decoder call produced as small events and
 * turns them into result records later, so that the decoder thread does no formatting. Live capture
 * and replay share it. Not thread safe: callers serialize begin, callbacks and end.
 */
public final class TraceCapture implements TelemetryInput.StateSink, TelemetryInput.Observer, DctController.Sink {
    private static final int SIGNAL = 0, UNAVAILABLE = 1, FRAME = 2, DISCARD = 3, RECORD = 4, REJECTED = 5, VALUE = 6, DCT = 7;

    public static final class Event {
        final int kind;
        final Object[] args;
        Event(int kind, Object... args) { this.kind = kind; this.args = args; }
    }

    private List<Event> events;
    private String pendingReason;

    /** Starts collecting. Pass the returned value to {@link #end}. Callbacks outside a collection are ignored. */
    public List<Event> begin() {
        List<Event> previous = events;
        events = new ArrayList<Event>();
        pendingReason = null;
        return previous;
    }

    public List<Event> end(List<Event> previous) {
        List<Event> result = events;
        events = previous;
        return result;
    }

    public void onSignal(String id, Object value, String unit, String source, long at) {
        if (events != null) events.add(new Event(SIGNAL, id, value, unit, source, Long.valueOf(at)));
    }
    public void onUnavailable(String id, String source, long at) {
        if (events == null) return;
        events.add(new Event(UNAVAILABLE, id, source, Long.valueOf(at), pendingReason == null ? "UNSPECIFIED" : pendingReason));
        pendingReason = null;
    }
    public void frame(boolean accepted, String reason, int type, int count) {
        if (events != null) events.add(new Event(FRAME, Boolean.valueOf(accepted), reason, Integer.valueOf(type), Integer.valueOf(count)));
    }
    public void discard(int bytes) {
        if (events != null) events.add(new Event(DISCARD, Integer.valueOf(bytes)));
    }
    public void record(int function, byte[] data, boolean accepted, String reason) {
        if (events != null) events.add(new Event(RECORD, Integer.valueOf(function), data.clone(), Boolean.valueOf(accepted), reason));
    }
    public void inputRejected(String reason) {
        if (events != null) events.add(new Event(REJECTED, reason));
    }
    public void unavailableReason(String id, String source, String reason) { pendingReason = reason; }
    /** A returned value that is not a signal, such as the transmission query. */
    public void value(String name, Object value) {
        if (events != null) events.add(new Event(VALUE, name, value));
    }
    public void onTemperature(String id, Float value, long at) {
        if (events != null) events.add(new Event(DCT, id, value, Long.valueOf(at)));
    }

    static List<Map<String, Object>> records(List<Event> events, long t) {
        List<Map<String, Object>> results = new ArrayList<Map<String, Object>>(events.size());
        for (Event event : events) {
            Object[] a = event.args;
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            out.put("rec", "out"); out.put("t", Long.valueOf(t));
            switch (event.kind) {
                case SIGNAL:
                    out.put("kind", "signal"); out.put("sig", a[0]); out.put("value", a[1]); out.put("unit", a[2]);
                    out.put("src", a[3]); out.put("at", a[4]);
                    break;
                case UNAVAILABLE:
                    out.put("kind", "unavailable"); out.put("sig", a[0]); out.put("src", a[1]); out.put("at", a[2]);
                    out.put("reason", a[3]);
                    break;
                case FRAME:
                    out.put("kind", "frame"); out.put("result", Boolean.TRUE.equals(a[0]) ? "accepted" : "rejected");
                    out.put("reason", a[1]); out.put("type", hex(((Integer) a[2]).intValue())); out.put("count", a[3]);
                    break;
                case DISCARD:
                    out.put("kind", "discard"); out.put("bytes", a[0]); out.put("reason", "NO_HEADER");
                    break;
                case RECORD:
                    byte[] data = (byte[]) a[1];
                    out.put("kind", "record"); out.put("fn", hex(((Integer) a[0]).intValue()));
                    out.put("len", Integer.valueOf(data.length)); out.put("hex", TraceHex.encode(data));
                    out.put("result", Boolean.TRUE.equals(a[2]) ? "accepted" : "dropped"); out.put("reason", a[3]);
                    break;
                case REJECTED:
                    out.put("kind", "input_rejected"); out.put("reason", a[0]);
                    break;
                case VALUE:
                    out.put("kind", "value"); out.put("name", a[0]); out.put("value", a[1]);
                    break;
                default:
                    out.put("kind", "dct"); out.put("sig", a[0]); out.put("value", a[1]); out.put("at", a[2]);
            }
            results.add(out);
        }
        return results;
    }

    private static String hex(int value) { return String.format(java.util.Locale.ROOT, "0x%02x", value); }
}
