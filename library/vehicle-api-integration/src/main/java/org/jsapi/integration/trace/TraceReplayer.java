package org.jsapi.integration.trace;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jsapi.plugin.VehicleType;

/** Replays a trace at the decoder boundary and compares the results with the recorded ones. */
public final class TraceReplayer {
    public enum Verdict { MATCH, VALUE_DIFF, MISSING_ON_HOST, EXTRA_ON_HOST, ORDER_DIFF, EXCLUDED }

    /** Header value of {@code capture.scope} for a trace without result records. */
    static final String INPUTS_ONLY = "inputs";
    private static final int SHOWN = 20;

    public static final class Report {
        private final int[] counts = new int[Verdict.values().length];
        private final List<String> differences = new ArrayList<String>();
        private final boolean compared;
        private Report(boolean compared) { this.compared = compared; }
        /** False for an inputs-only trace: it has no recorded results to compare with. */
        public boolean isCompared() { return compared; }
        public int count(Verdict verdict) { return counts[verdict.ordinal()]; }
        /** True when results were compared and nothing differs; order differences are warnings only. */
        public boolean matches() {
            return compared && count(Verdict.VALUE_DIFF) == 0 && count(Verdict.MISSING_ON_HOST) == 0 && count(Verdict.EXTRA_ON_HOST) == 0;
        }
        private void add(Verdict verdict, long cause, Map<String, Object> device, Map<String, Object> host) {
            counts[verdict.ordinal()]++;
            if (verdict != Verdict.MATCH && verdict != Verdict.EXCLUDED && differences.size() < SHOWN)
                differences.add(verdict + " cause=" + cause + " device=" + describe(device) + " host=" + describe(host));
        }
        private static String describe(Map<String, Object> result) {
            return result == null ? "-" : TraceJson.encode(compared(result));
        }
        public String text() {
            StringBuilder out = new StringBuilder();
            if (!compared) out.append("NOT_COMPARED inputs-only trace\n");
            for (Verdict verdict : Verdict.values()) out.append(verdict).append('=').append(count(verdict)).append('\n');
            for (String difference : differences) out.append(difference).append('\n');
            return out.toString();
        }
    }

    private TraceReplayer() { }

    private static TraceDriver driver(TraceReader.Trace trace) {
        Object profile = trace.header.get("profile");
        if (!(profile instanceof String)) throw new IllegalArgumentException("trace has no profile");
        return new TraceDriver(VehicleType.valueOf((String) profile));
    }

    /** Recomputes the result records of a trace, each with the seq of its input as {@code cause}. */
    public static List<Map<String, Object>> results(TraceReader.Trace trace) {
        TraceDriver driver = driver(trace);
        List<Map<String, Object>> all = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> record : trace.records) {
            if ("gap".equals(record.get("rec")) && "hscan".equals(record.get("path"))) driver.resetFrameAssembly();
            if (!"in".equals(record.get("rec"))) continue;
            for (Map<String, Object> result : driver.apply(record)) {
                result.put("cause", record.get("seq"));
                all.add(result);
            }
        }
        return all;
    }

    public static Report replay(TraceReader.Trace trace) {
        TraceDriver driver = driver(trace);
        if (INPUTS_ONLY.equals(trace.header.get("capture.scope"))) return new Report(false);
        Map<Long, List<Map<String, Object>>> recorded = new HashMap<Long, List<Map<String, Object>>>();
        for (Map<String, Object> record : trace.records) if ("out".equals(record.get("rec"))) {
            Long cause = (Long) record.get("cause");
            List<Map<String, Object>> list = recorded.get(cause);
            if (list == null) recorded.put(cause, list = new ArrayList<Map<String, Object>>());
            list.add(record);
        }
        Report report = new Report(true);
        boolean hscanHole = false;
        // Per path with a hole: ids already seen again since then.
        Map<String, Set<Object>> holes = new HashMap<String, Set<Object>>();
        for (Map<String, Object> record : trace.records) {
            if ("gap".equals(record.get("rec"))) {
                String path = String.valueOf(record.get("path"));
                if ("hscan".equals(path)) { hscanHole = true; driver.resetFrameAssembly(); }
                else holes.put(path, new HashSet<Object>());
                continue;
            }
            if (!"in".equals(record.get("rec"))) continue;
            long seq = ((Number) record.get("seq")).longValue();
            List<Map<String, Object>> host = driver.apply(record);
            List<Map<String, Object>> device = recorded.remove(Long.valueOf(seq));
            if (device == null) device = new ArrayList<Map<String, Object>>();
            if (!"delivered".equals(record.get("delivery"))) {
                for (Map<String, Object> result : device) report.add(Verdict.MISSING_ON_HOST, seq, result, null);
                continue;
            }
            boolean excluded = false;
            String path = (String) record.get("path");
            if (hscanHole && "hscan".equals(path)) {
                excluded = true;
                if (acceptedFrame(device) || acceptedFrame(host)) hscanHole = false;
            }
            Set<Object> seen = holes.get(path);
            if (seen != null && seen.add(record.get("id"))) excluded = true;
            if (excluded) {
                for (int i = Math.max(device.size(), host.size()); i > 0; i--) report.add(Verdict.EXCLUDED, seq, null, null);
            } else compare(report, seq, device, host);
        }
        for (Map.Entry<Long, List<Map<String, Object>>> orphan : recorded.entrySet())
            for (Map<String, Object> result : orphan.getValue())
                report.add(Verdict.MISSING_ON_HOST, orphan.getKey().longValue(), result, null);
        return report;
    }

    private static boolean acceptedFrame(List<Map<String, Object>> results) {
        for (Map<String, Object> result : results)
            if ("frame".equals(result.get("kind")) && "accepted".equals(result.get("result"))) return true;
        return false;
    }

    private static void compare(Report report, long cause, List<Map<String, Object>> device, List<Map<String, Object>> host) {
        boolean[] used = new boolean[host.size()];
        int[] partner = new int[device.size()];
        // Identical results pair first so a single changed value does not shift its neighbours.
        for (int i = 0; i < device.size(); i++) {
            partner[i] = -1;
            for (int j = 0; j < host.size() && partner[i] < 0; j++)
                if (!used[j] && same(compared(device.get(i)), compared(host.get(j)))) { partner[i] = j; used[j] = true; }
        }
        int previous = -1;
        for (int i = 0; i < device.size(); i++) {
            if (partner[i] >= 0) {
                report.add(partner[i] < previous ? Verdict.ORDER_DIFF : Verdict.MATCH, cause, device.get(i), host.get(partner[i]));
                previous = Math.max(previous, partner[i]);
                continue;
            }
            int other = -1;
            for (int j = 0; j < host.size() && other < 0; j++)
                if (!used[j] && identity(device.get(i)).equals(identity(host.get(j)))) other = j;
            if (other < 0) report.add(Verdict.MISSING_ON_HOST, cause, device.get(i), null);
            else { used[other] = true; report.add(Verdict.VALUE_DIFF, cause, device.get(i), host.get(other)); }
        }
        for (int j = 0; j < host.size(); j++) if (!used[j]) report.add(Verdict.EXTRA_ON_HOST, cause, null, host.get(j));
    }

    private static String identity(Map<String, Object> result) {
        return result.get("kind") + "|" + result.get("sig") + "|" + result.get("name") + "|" + result.get("fn") + "|" + result.get("src");
    }

    private static Map<String, Object> compared(Map<String, Object> result) {
        Map<String, Object> copy = new LinkedHashMap<String, Object>(result);
        copy.remove("rec"); copy.remove("seq"); copy.remove("t"); copy.remove("cause");
        return copy;
    }

    private static boolean same(Map<String, Object> device, Map<String, Object> host) {
        if (!device.keySet().equals(host.keySet())) return false;
        for (Map.Entry<String, Object> entry : device.entrySet()) {
            Object a = entry.getValue(), b = host.get(entry.getKey());
            if (a == null || b == null) { if (a != b) return false; }
            else if (a instanceof Number && b instanceof Number) {
                if (decimal(a) != decimal(b)) return false;
                if (decimal(a)) {
                    // Dalvik and host float results have not been shown to be bit identical: allow 1 ulp.
                    long x = Float.floatToIntBits(((Number) a).floatValue()), y = Float.floatToIntBits(((Number) b).floatValue());
                    if (Math.abs(x - y) > 1) return false;
                } else if (((Number) a).longValue() != ((Number) b).longValue()) return false;
            } else if (!a.equals(b)) return false;
        }
        return true;
    }

    private static boolean decimal(Object value) { return value instanceof Float || value instanceof Double; }
}
