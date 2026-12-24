package org.jsapi.tester;

import java.util.Collection;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;
import org.jsapi.core.SignalReading;

/** Lines of the field session file and the one-line summary the host script reads. No Android types. */
final class FieldRecord {
    static final String[] LINKS = {"hscan", "nmode", "micom", "ignition", "pgs", "dct"};

    private FieldRecord() { }

    /** Step names come from the host script; anything else is refused so no free text is stored. */
    static boolean validStep(String step) { return step != null && step.matches("[A-Z0-9_]{1,40}"); }

    /** The trace only accepts its own fixed markers. */
    static String marker(String step) {
        if (step.startsWith("GEAR_R")) return "GEAR_R";
        if (step.startsWith("GEAR_N")) return "GEAR_N";
        if (step.startsWith("GEAR_D")) return "GEAR_D";
        if (step.startsWith("IDLE")) return "IDLE_P";
        if (step.startsWith("DRIVE")) return "STEADY_SPEED";
        return "OTHER";
    }

    static JSONObject state(String record, long now, String step, Collection<String> ids,
            Map<String, SignalReading<?>> readings) throws JSONException {
        JSONObject signals = new JSONObject();
        for (String id : ids) {
            SignalReading<?> reading = readings.get(id);
            if (reading == null) continue;
            JSONObject one = new JSONObject();
            one.put("s", reading.getState().name());
            Object value = reading.getValue();
            if (value instanceof Number) {
                double number = ((Number) value).doubleValue();
                if (!Double.isNaN(number) && !Double.isInfinite(number)) one.put("v", number);
            } else if (value instanceof Boolean || value instanceof String) one.put("v", value);
            if (reading.getUnit() != null && reading.getUnit().length() > 0) one.put("u", reading.getUnit());
            if (reading.getErrorCode() != null) one.put("e", reading.getErrorCode());
            if (reading.getReceivedAtMillis() > 0) {
                one.put("a", now - reading.getReceivedAtMillis());
                one.put("p", reading.getSourceId());
            }
            signals.put(id, one);
        }
        JSONObject line = new JSONObject();
        line.put("rec", record);
        line.put("t", now);
        line.put("step", step);
        line.put("signals", signals);
        return line;
    }

    static String link(SignalReading<?> reading) {
        if (reading == null) return "UNSUPPORTED";
        if (Boolean.TRUE.equals(reading.getValue())) return "OK";
        return reading.getErrorCode() != null ? reading.getErrorCode() : reading.getState().name();
    }

    /** Status only: no vehicle values reach the shared system log. */
    static String summary(long now, String step, String trace, long bytes, long dropped, int files,
            Collection<String> ids, Map<String, SignalReading<?>> readings) {
        StringBuilder out = new StringBuilder("FIELD v=1 t=").append(now).append(" step=").append(step)
                .append(" trace=").append(trace).append(" bytes=").append(bytes).append(" dropped=").append(dropped)
                .append(" files=").append(files);
        for (String link : LINKS) out.append(' ').append(link).append('=').append(link(readings.get(link + ".connection")));
        int available = 0, total = 0;
        for (String id : ids) {
            if (id.endsWith(".connection")) continue;
            total++;
            SignalReading<?> reading = readings.get(id);
            if (reading != null && reading.isAvailable()) available++;
        }
        return out.append(" available=").append(available).append('/').append(total).toString();
    }
}
