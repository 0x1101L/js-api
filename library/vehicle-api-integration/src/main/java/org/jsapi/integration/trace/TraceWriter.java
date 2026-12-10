package org.jsapi.integration.trace;

import java.io.IOException;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes one trace as JSON Lines. {@link #offer} only queues, so it is safe on a decoder thread;
 * the owner calls {@link #drain} from its writer thread. An input and its results are queued or
 * dropped together, so a trace never holds results without their cause.
 */
public final class TraceWriter {
    public static final String FORMAT = "js-api-frame-trace";
    public static final int VERSION = 1;

    public static final class Limits {
        final long maxFileBytes, maxQueueBytes, hscanBytesPerSecond;
        final int eventsPerSecond;
        public Limits(long maxFileBytes, long maxQueueBytes, long hscanBytesPerSecond, int eventsPerSecond) {
            if (maxFileBytes <= 0 || maxQueueBytes <= 0 || hscanBytesPerSecond <= 0 || eventsPerSecond <= 0)
                throw new IllegalArgumentException("limits must be positive");
            this.maxFileBytes = maxFileBytes; this.maxQueueBytes = maxQueueBytes;
            this.hscanBytesPerSecond = hscanBytesPerSecond; this.eventsPerSecond = eventsPerSecond;
        }
        /** Provisional values until a vehicle trace shows the real rates. */
        public static Limits defaults() { return new Limits(32L << 20, 4L << 20, 64L << 10, 200); }
    }

    private static final class Group {
        Map<String, Object> first;
        List<Map<String, Object>> results;
        long bytes;
    }
    private static final class Gap { long events, bytes, from, to; String path, reason; }
    private static final class Rate { long second = Long.MIN_VALUE, used; }

    private final OutputStream out;
    private final Limits limits;
    private final MessageDigest digest;
    private final Object writeLock = new Object();
    private final List<Group> queue = new ArrayList<Group>();
    private final Map<String, Gap> gaps = new LinkedHashMap<String, Gap>();
    private final Map<String, Rate> rates = new java.util.HashMap<String, Rate>();
    private final Map<String, Object> counts = new LinkedHashMap<String, Object>();
    private final Map<String, Object> drops = new LinkedHashMap<String, Object>();
    private long queuedBytes, writtenBytes, seq;
    private volatile boolean full;
    private boolean finished;

    /** @param header fields beyond rec, seq, format and version; the caller supplies only allowed ones */
    public TraceWriter(OutputStream out, Map<String, Object> header, Limits limits) throws IOException {
        if (out == null || header == null || limits == null) throw new IllegalArgumentException("out, header and limits required");
        this.out = out; this.limits = limits;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
        Map<String, Object> line = new LinkedHashMap<String, Object>();
        line.put("rec", "header"); line.put("seq", Long.valueOf(seq++));
        line.put("format", FORMAT); line.put("version", Integer.valueOf(VERSION));
        for (Map.Entry<String, Object> entry : header.entrySet())
            if (!line.containsKey(entry.getKey())) line.put(entry.getKey(), entry.getValue());
        append(encode(line), true);
    }

    /** True once the size limit was reached; the owner should finish with SIZE_LIMIT. */
    public boolean isFull() { return full; }

    /**
     * Queues a record and the results it caused. Records with rec "in" are rate limited.
     * Returns false when dropped; the loss is reported by a later gap record.
     */
    public synchronized boolean offer(Map<String, Object> record, List<Map<String, Object>> results) {
        if (finished) throw new IllegalStateException("trace finished");
        Group group = new Group();
        group.first = record; group.results = results;
        long payload = number(record, "len");
        group.bytes = 128 + payload * 2;
        if (results != null) group.bytes += results.size() * 128L;
        long t = number(record, "t");
        String path = record.get("path") == null ? "other" : String.valueOf(record.get("path"));
        if (full) return drop(path, payload, t, "SIZE_LIMIT");
        if ("in".equals(record.get("rec")) && !"ctl".equals(path)) {
            String key = path + "/" + record.get("id");
            Rate rate = rates.get(key);
            if (rate == null) rates.put(key, rate = new Rate());
            if (rate.second != t / 1000) { rate.second = t / 1000; rate.used = 0; }
            boolean bytes = "hscan".equals(path);
            long cost = bytes ? payload : 1;
            if (rate.used + cost > (bytes ? limits.hscanBytesPerSecond : limits.eventsPerSecond))
                return drop(path, payload, t, "RATE_LIMIT");
            rate.used += cost;
        }
        if (queuedBytes + group.bytes > limits.maxQueueBytes) return drop(path, payload, t, "QUEUE_FULL");
        queueGaps();
        queue.add(group);
        queuedBytes += group.bytes;
        return true;
    }

    private boolean drop(String path, long bytes, long t, String reason) {
        Gap gap = gaps.get(path + "/" + reason);
        if (gap == null) {
            gap = new Gap(); gap.path = path; gap.reason = reason; gap.from = t;
            gaps.put(path + "/" + reason, gap);
        }
        gap.events++; gap.bytes += bytes; gap.to = t;
        Map<String, Object> total = nested(drops, reason);
        add(total, "events", 1); add(total, "bytes", bytes);
        return false;
    }

    private void queueGaps() {
        for (Gap gap : gaps.values()) {
            Group group = new Group();
            Map<String, Object> line = new LinkedHashMap<String, Object>();
            line.put("rec", "gap"); line.put("t", Long.valueOf(gap.to)); line.put("path", gap.path);
            line.put("events", Long.valueOf(gap.events)); line.put("bytes", Long.valueOf(gap.bytes));
            line.put("reason", gap.reason);
            line.put("from_t", Long.valueOf(gap.from)); line.put("to_t", Long.valueOf(gap.to));
            group.first = line;
            queue.add(group);
        }
        gaps.clear();
    }

    /** Writes everything queued so far. */
    public void drain() throws IOException {
        synchronized (writeLock) {
            List<Group> batch;
            synchronized (this) {
                batch = new ArrayList<Group>(queue);
                queue.clear();
                queuedBytes = 0;
            }
            for (Group group : batch) write(group);
            out.flush();
        }
    }

    private void write(Group group) throws IOException {
        long cause = seq;
        List<byte[]> lines = new ArrayList<byte[]>();
        List<Map<String, Object>> records = new ArrayList<Map<String, Object>>();
        records.add(withSeq(group.first, seq, -1));
        if (group.results != null)
            for (Map<String, Object> result : group.results) records.add(withSeq(result, cause + records.size(), cause));
        long size = 0;
        for (Map<String, Object> record : records) {
            byte[] line = encode(record);
            lines.add(line); size += line.length;
        }
        // Gap lines are the record of what was lost, so they are written even past the size limit.
        if (!"gap".equals(group.first.get("rec")) && (full || writtenBytes + size > limits.maxFileBytes)) {
            synchronized (this) {
                full = true;
                drop(String.valueOf(group.first.get("path")), number(group.first, "len"), number(group.first, "t"), "SIZE_LIMIT");
            }
            return;
        }
        for (int i = 0; i < lines.size(); i++) {
            append(lines.get(i), true);
            count(records.get(i));
        }
        seq += lines.size();
    }

    /** Writes pending gaps and the footer. The caller closes the stream. */
    public void finish(String end, long t, boolean complete) throws IOException {
        synchronized (writeLock) {
            synchronized (this) {
                if (finished) return;
                finished = true;
                queueGaps();
            }
            drain();
            synchronized (this) { queueGaps(); }
            drain();
            Map<String, Object> footer = new LinkedHashMap<String, Object>();
            footer.put("rec", "footer"); footer.put("seq", Long.valueOf(seq)); footer.put("t", Long.valueOf(t));
            footer.put("end", end); footer.put("complete", Boolean.valueOf(complete));
            footer.put("counts", counts); footer.put("drops", drops);
            footer.put("sha256", TraceHex.encode(digest.digest()));
            append(encode(footer), false);
            out.flush();
        }
    }

    private static Map<String, Object> withSeq(Map<String, Object> record, long seq, long cause) {
        Map<String, Object> line = new LinkedHashMap<String, Object>();
        line.put("rec", record.get("rec"));
        line.put("seq", Long.valueOf(seq));
        if (record.containsKey("t")) line.put("t", record.get("t"));
        if (cause >= 0) line.put("cause", Long.valueOf(cause));
        for (Map.Entry<String, Object> entry : record.entrySet())
            if (!line.containsKey(entry.getKey())) line.put(entry.getKey(), entry.getValue());
        return line;
    }

    private void count(Map<String, Object> record) {
        Object rec = record.get("rec");
        if ("in".equals(rec)) add(counts, "in:" + record.get("path") + "/" + record.get("id"), 1);
        else if ("out".equals(rec)) add(counts, "out:" + record.get("kind"), 1);
    }

    private static byte[] encode(Map<String, Object> line) throws IOException {
        return (TraceJson.encode(line) + "\n").getBytes("UTF-8");
    }

    private void append(byte[] line, boolean hashed) throws IOException {
        out.write(line);
        writtenBytes += line.length;
        if (hashed) digest.update(line);
    }

    private static long number(Map<String, Object> record, String key) {
        Object value = record.get(key);
        return value instanceof Number ? ((Number) value).longValue() : 0;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> nested(Map<String, Object> parent, String key) {
        Map<String, Object> child = (Map<String, Object>) parent.get(key);
        if (child == null) parent.put(key, child = new LinkedHashMap<String, Object>());
        return child;
    }

    private static void add(Map<String, Object> map, String key, long amount) {
        map.put(key, Long.valueOf(number(map, key) + amount));
    }
}
