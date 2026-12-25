package org.jsapi.integration.trace;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;
import org.jsapi.integration.telemetry.DctController;

/**
 * Diagnostic only, not an app contract. Records one trace file from a live session. Start it with
 * {@code JsApi.startTrace}. Apps use {@link #stop}, {@link #status}, {@link #marker} and
 * {@link #recover}; the remaining public methods are the library's capture hooks.
 */
public final class TraceRecorder {
    /** Free bytes on the file system that holds {@code directory}. */
    public interface SpaceProbe { long usableBytes(File directory); }
    /** Wall clock, only used for the UTC date in the header. */
    public interface WallClock { long currentTimeMillis(); }

    public static final class Config {
        static final long DEFAULT_DURATION = 5 * 60000L, MAX_DURATION = 30 * 60000L;
        static final long DEFAULT_BYTES = 32L << 20, MAX_BYTES = 64L << 20;
        private final SpaceProbe space;
        private final WallClock wall;
        private final long durationMillis, maxBytes;
        private final boolean results;

        public Config(SpaceProbe space) {
            this(space, new WallClock() {
                public long currentTimeMillis() { return System.currentTimeMillis(); }
            }, DEFAULT_DURATION, DEFAULT_BYTES, false);
        }
        private Config(SpaceProbe space, WallClock wall, long durationMillis, long maxBytes, boolean results) {
            if (space == null || wall == null) throw new IllegalArgumentException("space probe and wall clock required");
            if (durationMillis <= 0 || durationMillis > MAX_DURATION || maxBytes <= 0 || maxBytes > MAX_BYTES)
                throw new IllegalArgumentException("limit out of range");
            this.space = space; this.wall = wall; this.durationMillis = durationMillis; this.maxBytes = maxBytes; this.results = results;
        }
        public Config withMaxDurationMillis(long value) { return new Config(space, wall, value, maxBytes, results); }
        public Config withMaxBytes(long value) { return new Config(space, wall, durationMillis, value, results); }
        public Config withWallClock(WallClock value) { return new Config(space, value, durationMillis, maxBytes, results); }
        /**
         * Also writes what the decoder made of every input. Off by default: {@link TraceReplayer#results}
         * recomputes it, and on the vehicle it was 90 % of the file and more than the writer could keep up with.
         * Turn it on only to compare the device's decoder with the host's.
         */
        public Config withResults(boolean value) { return new Config(space, wall, durationMillis, maxBytes, value); }
    }

    /** A new recording was not started; {@link #getCode} is a fixed code. */
    public static final class RefusedException extends IOException {
        private final String code;
        public RefusedException(String code) { super(code); this.code = code; }
        public String getCode() { return code; }
    }

    public static final class Status {
        private final long elapsed, bytes, dropped;
        private final String end;
        private final boolean finished, failed;
        private final File file;
        private Status(long elapsed, long bytes, long dropped, String end, boolean finished, boolean failed, File file) {
            this.elapsed = elapsed; this.bytes = bytes; this.dropped = dropped; this.end = end;
            this.finished = finished; this.failed = failed; this.file = file;
        }
        public long getElapsedMillis() { return elapsed; }
        /** Uncompressed bytes written. */
        public long getBytes() { return bytes; }
        public long getDroppedEvents() { return dropped; }
        /** Null while recording. */
        public String getEndReason() { return end; }
        /** True once the file is closed. */
        public boolean isFinished() { return finished; }
        /** True when writing or compressing failed; a .partial file may remain for {@link #recover}. */
        public boolean isFailed() { return failed; }
        public File getFile() { return file; }
    }

    private static final int MAX_FILES = 5;
    private static final long MAX_TOTAL = 128L << 20, IGNITION_GRACE = 10000, FLUSH_MILLIS = 1000, FLUSH_BYTES = 64 << 10;
    private static final long DCT_DEADLINE = 2500;
    private static final String PREFIX = "trace-", PARTIAL = ".jsonl.partial", DONE = ".jsonl.gz";
    private static final List<String> MARKERS = Arrays.asList("IDLE_P", "GEAR_R", "GEAR_N", "GEAR_D", "STEADY_SPEED",
            "ACCEL", "BRAKE", "NMODE_ON", "NMODE_OFF", "OTHER");
    private static final String[] BUILD_KEYS = {"product", "device", "model", "board", "brand", "manufacturer",
            "sdk_int", "release", "incremental", "display", "id", "type", "tags", "fingerprint"};
    private static final String[] SOURCE_KEYS = {"hscan", "nmode", "micom", "bcm", "pgs", "dct", "regulation"};
    private static final Set<String> ACTIVE = new HashSet<String>();

    private final File partial, done;
    private final FileOutputStream file;
    private final OutputStream out;
    private final TraceWriter writer;
    private final DctController.Clock clock;
    private final Config config;
    private final long start;
    private final Object ioLock = new Object();
    private Thread thread;
    // Guarded by this.
    private String end;
    private long endAt, ignitionDeadline = -1, lastDrain;
    private int markers;
    private volatile boolean finished, failed;
    /** Set once the .gz file exists, so {@link #status()} can name the file without touching storage. */
    private volatile boolean compressed;
    // Capture state, touched only by the caller's serialized hooks.
    private int querySetting = -1;
    private String queryValue;
    private boolean dctEnabled, dctSynced;
    private long dctRequestAt = -1;
    private Integer restriction;

    private TraceRecorder(File partial, File done, Map<String, Object> header, DctController.Clock clock,
            Config config, long start) throws IOException {
        this.partial = partial; this.done = done; this.clock = clock; this.config = config;
        this.start = start; this.lastDrain = start;
        file = new FileOutputStream(partial);
        out = new BufferedOutputStream(file, 64 << 10);
        TraceWriter.Limits defaults = TraceWriter.Limits.defaults();
        writer = new TraceWriter(out, header, new TraceWriter.Limits(config.maxBytes, defaults.maxQueueBytes,
                defaults.hscanBytesPerSecond, defaults.eventsPerSecond));
    }

    /**
     * Library hook behind {@code JsApi.startTrace}.
     * @param fields caller header values; keys outside the allow list and malformed values are discarded
     * @param threaded false lets a test drive {@link #poll} itself
     */
    public static TraceRecorder open(File directory, Map<String, ?> fields, String profile, String mode,
            String modeReason, DctController.Clock clock, Config config, boolean threaded) throws IOException {
        if (directory == null || profile == null || clock == null || config == null)
            throw new IllegalArgumentException("directory, profile, clock and config required");
        synchronized (ACTIVE) {
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("cannot create trace directory");
            int files = 0;
            long total = 0;
            for (File existing : list(directory)) {
                String name = existing.getName();
                if (!name.startsWith(PREFIX) || !(name.endsWith(PARTIAL) || name.endsWith(DONE))) continue;
                files++; total += existing.length();
            }
            if (files >= MAX_FILES || total >= MAX_TOTAL) throw new RefusedException("RETENTION_FULL");
            if (config.space.usableBytes(directory) < config.maxBytes * 4) throw new RefusedException("STORAGE_LOW");
            long now = clock.now();
            String id = UUID.randomUUID().toString();
            Map<String, Object> header = new LinkedHashMap<String, Object>();
            header.put("trace_id", id);
            SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            date.setTimeZone(TimeZone.getTimeZone("UTC"));
            header.put("created_utc_date", date.format(new Date(config.wall.currentTimeMillis())));
            header.put("clock", "elapsedRealtime_ms");
            header.put("t0", Long.valueOf(now));
            header.put("profile", profile);
            header.put("eligibility.mode", mode);
            header.put("eligibility.reason", modeReason);
            header.put("capture.max_duration_s", Long.valueOf(config.durationMillis / 1000));
            header.put("capture.max_bytes", Long.valueOf(config.maxBytes));
            TraceWriter.Limits defaults = TraceWriter.Limits.defaults();
            header.put("capture.rate_limits", "hscan_bytes_per_s=" + defaults.hscanBytesPerSecond
                    + ",events_per_s=" + defaults.eventsPerSecond);
            header.put("capture.scope", config.results ? "full" : TraceReplayer.INPUTS_ONLY);
            allowed(fields, header);
            File partial = new File(directory, PREFIX + id + PARTIAL);
            TraceRecorder recorder = new TraceRecorder(partial, new File(directory, PREFIX + id + DONE),
                    header, clock, config, now);
            ACTIVE.add(partial.getAbsolutePath());
            if (threaded) recorder.startThread();
            return recorder;
        }
    }

    private static void allowed(Map<String, ?> fields, Map<String, Object> header) {
        if (fields == null) return;
        List<String> keys = new ArrayList<String>(Arrays.asList("library.version", "library.commit", "app.package",
                "app.version_name", "app.version_code", "app.signing_sha256", "app.apk_sha256",
                "vehicle_note.transmission", "vehicle_note.market", "vehicle_note.nmode_present"));
        for (String key : BUILD_KEYS) keys.add("build." + key);
        for (String key : SOURCE_KEYS) keys.add("sources." + key);
        for (String key : keys) {
            if (!fields.containsKey(key)) continue;
            Object value = fields.get(key);
            if (acceptable(key, value)) header.put(key, value);
        }
    }

    private static boolean acceptable(String key, Object value) {
        if (key.equals("vehicle_note.nmode_present")) return value == null || value instanceof Boolean;
        if (key.equals("library.commit") && value == null) return true;
        if (key.equals("app.version_code") || key.equals("build.sdk_int"))
            return value instanceof Integer || value instanceof Long;
        if (!(value instanceof String) || ((String) value).length() > 256) return false;
        String text = (String) value;
        if (key.equals("library.commit")) return text.matches("[0-9a-f]{7,40}(-dirty)?");
        if (key.endsWith("sha256")) return text.matches("[0-9a-fA-F]{64}");
        if (key.equals("vehicle_note.transmission")) return Arrays.asList("DCT", "MANUAL", "AT", "UNKNOWN").contains(text);
        if (key.equals("vehicle_note.market")) return Arrays.asList("KR", "OTHER").contains(text);
        if (key.startsWith("sources.")) return Arrays.asList("enabled", "disabled", "unavailable").contains(text);
        return true;
    }

    // ---- App controls ----

    /** Ends with USER_STOP. The writer thread closes the file; watch {@link Status#isFinished}. */
    public void stop() { end("USER_STOP"); }

    public Status status() {
        long bytes = writer.writtenBytes(), dropped = writer.droppedEvents();
        synchronized (this) {
            long until = end == null ? clock.now() : endAt;
            return new Status(until - start, bytes, dropped, end, finished, failed, compressed ? done : partial);
        }
    }

    /** Adds a user marker. Only the fixed codes are accepted; there is no free text. */
    public void marker(String code) {
        if (!MARKERS.contains(code)) throw new IllegalArgumentException("unknown marker");
        synchronized (this) {
            if (!isActive()) return;
            Map<String, Object> line = line("marker", clock.now());
            line.put("n", Integer.valueOf(++markers));
            line.put("label", code);
            writer.offer(line, null);
        }
    }

    // ---- Capture hooks ----

    /** False once an end reason is set; also applies the time limits. */
    public synchronized boolean isActive() {
        if (end != null) return false;
        long now = clock.now();
        if (ignitionDeadline >= 0 && now >= ignitionDeadline) finishRequest("IGNITION_OFF", now);
        else if (now - start >= config.durationMillis) finishRequest("TIME_LIMIT", now);
        return end == null;
    }

    public void end(String reason) {
        synchronized (this) { if (end == null) finishRequest(reason, clock.now()); }
        // Without a writer thread (host tests) the caller closes the file.
        if (thread == null) poll();
    }

    private void finishRequest(String reason, long now) { end = reason; endAt = now; }

    /** False when only inputs are written, so the decoder needs no observer. */
    public boolean recordsResults() { return config.results; }

    /** An input record. {@code reason} is null for an input handed to the decoder. */
    public synchronized void input(final long t, final String path, final String id, byte[] bytes, final Object value,
            final String reason, List<TraceCapture.Event> results) {
        if (!isActive()) return;
        final List<TraceCapture.Event> events = config.results ? results : null;
        final byte[] copy = bytes == null ? null : bytes.clone();
        writer.offer(new TraceWriter.Group("in", path, id, copy == null ? 0 : copy.length, t,
                events == null ? 0 : events.size()) {
            Map<String, Object> first() { return TraceDriver.input(t, path, id, copy, value, reason); }
            List<Map<String, Object>> results() { return events == null ? null : TraceCapture.records(events, t); }
        });
    }

    /** A real ignition observation; false starts the grace period that ends the trace. */
    public void ignition(long t, boolean value, boolean initial, String reason) {
        synchronized (this) {
            input(t, "oem", initial ? "ignition_initial" : "ignition", new byte[] {(byte) (value ? 1 : 0)},
                    Boolean.valueOf(value), reason, null);
            if (value) ignitionDeadline = -1;
            else if (ignitionDeadline < 0) ignitionDeadline = t + IGNITION_GRACE;
        }
    }

    /** Recorded when the setting or the answer changes. The result is part of {@code events}. */
    public void transmissionQuery(long t, int setting, String value, List<TraceCapture.Event> events) {
        if (setting == querySetting && value.equals(queryValue)) return;
        querySetting = setting; queryValue = value;
        input(t, "ctl", "transmission_query", null, Integer.valueOf(setting), null, events);
    }

    /** The decoder was reset, so the next transmission query is recorded again. */
    public void decoderReset(long t) {
        querySetting = -1; queryValue = null;
        input(t, "ctl", "reset", null, null, null, null);
    }

    public void dctEnabled(long t, boolean value, List<TraceCapture.Event> events) {
        if (value == dctEnabled) return;
        dctEnabled = value;
        dctSynced = false;
        dctRequestAt = -1;
        input(t, "ctl", "dct_enabled", null, Boolean.valueOf(value), null, events);
    }

    /** Only ticks that sent a request, timed one out or produced a result are recorded. */
    public void dctTick(long t, byte[] request, List<TraceCapture.Event> events) {
        boolean timedOut = dctRequestAt >= 0 && t >= dctRequestAt + DCT_DEADLINE;
        if (request == null && !timedOut && events.isEmpty()) return;
        if (timedOut) dctRequestAt = -1;
        input(t, "ctl", "tick", null, null, null, events);
        if (request != null) {
            dctSynced = true; dctRequestAt = t;
            input(t, "oem", "dct_request", request, null, null, null);
        }
    }

    /** False for a reply to a request sent before this trace, which replay cannot reproduce. */
    public boolean dctReplyExpected() { return dctSynced; }

    public void dctReply(long t, byte[] reply, List<TraceCapture.Event> events) {
        if (dctSynced) dctRequestAt = -1;
        input(t, "oem", "dct_reply", reply, null, dctSynced ? null : "BEFORE_TRACE", events);
    }

    /** Context only; recorded on change. */
    public void restriction(long t, int value) {
        if (restriction != null && restriction.intValue() == value) return;
        restriction = Integer.valueOf(value);
        input(t, "oem", "display_restriction",
                new byte[] {(byte) (value >>> 24), (byte) (value >>> 16), (byte) (value >>> 8), (byte) value},
                Integer.valueOf(value), null, null);
    }

    public synchronized void connection(long t, String path, boolean connected, String code) {
        if (!isActive()) return;
        Map<String, Object> line = line("conn", t);
        line.put("path", path);
        line.put("state", connected ? "connected" : "failed");
        line.put("code", code);
        writer.offer(line, null);
    }

    public synchronized void setting(long t, String transmission, boolean dctTemperature, boolean raw) {
        if (!isActive()) return;
        Map<String, Object> line = line("setting", t);
        line.put("transmission", transmission);
        line.put("dct_temperature", Boolean.valueOf(dctTemperature));
        line.put("raw", Boolean.valueOf(raw));
        writer.offer(line, null);
    }

    /** Marks that the recording joined a running session: replay must not compare across this point. */
    public synchronized void barrier(long t) {
        if (!isActive()) return;
        for (String path : new String[] {"hscan", "nmode", "micom", "oem", "ctl"}) {
            Map<String, Object> line = line("gap", t);
            line.put("path", path);
            line.put("events", Long.valueOf(0));
            line.put("bytes", Long.valueOf(0));
            line.put("reason", "MID_START");
            line.put("from_t", Long.valueOf(t));
            line.put("to_t", Long.valueOf(t));
            writer.offer(line, null);
        }
    }

    private static Map<String, Object> line(String rec, long t) {
        Map<String, Object> line = new LinkedHashMap<String, Object>();
        line.put("rec", rec); line.put("t", Long.valueOf(t));
        return line;
    }

    // ---- Writing ----

    private void startThread() {
        thread = new Thread(new Runnable() {
            public void run() {
                while (!finished) {
                    try { Thread.sleep(100L); }
                    catch (InterruptedException ignored) { }
                    boolean due;
                    synchronized (TraceRecorder.this) {
                        due = !isActive() || clock.now() - lastDrain >= FLUSH_MILLIS || writer.queuedBytes() >= FLUSH_BYTES;
                    }
                    if (due) poll();
                }
            }
        }, "jsapi-trace-writer");
        thread.setDaemon(true);
        thread.start();
    }

    /** Writes the queue, applies the limits and closes the file once an end reason is set. */
    public void poll() {
        synchronized (ioLock) {
            if (finished) return;
            try {
                if (isActive() && config.space.usableBytes(partial.getParentFile()) < config.maxBytes * 2) request("STORAGE_LOW");
                writer.drain();
                synchronized (this) { lastDrain = clock.now(); }
                if (writer.isFull()) request("SIZE_LIMIT");
                String reason;
                long at;
                synchronized (this) { reason = end; at = endAt; }
                if (reason != null) close(reason, at);
            } catch (IOException e) {
                fail();
            } catch (RuntimeException e) {
                fail();
            }
        }
    }

    private synchronized void request(String reason) { if (end == null) finishRequest(reason, clock.now()); }

    private void close(String reason, long at) throws IOException {
        writer.finish(reason, at, true);
        out.flush();
        file.getFD().sync();
        out.close();
        InputStream in = new FileInputStream(partial);
        try { compress(in, null, done); }
        finally { in.close(); }
        compressed = true;
        release();
        if (!partial.delete()) failed = true;
        finished = true;
    }

    private void fail() {
        failed = true;
        request("STORAGE_LOW");
        try { out.close(); } catch (IOException ignored) { }
        release();
        finished = true;
    }

    private void release() { synchronized (ACTIVE) { ACTIVE.remove(partial.getAbsolutePath()); } }

    /** Copies {@code source} (and then {@code footer}) into a gzip file that appears only when complete. */
    private static void compress(InputStream source, byte[] footer, File target) throws IOException {
        File temporary = new File(target.getPath() + ".tmp");
        FileOutputStream stream = new FileOutputStream(temporary);
        try {
            GZIPOutputStream gzip = new GZIPOutputStream(stream);
            byte[] buffer = new byte[8192];
            int count;
            while ((count = source.read(buffer)) >= 0) gzip.write(buffer, 0, count);
            if (footer != null) gzip.write(footer);
            gzip.finish();
            stream.getFD().sync();
        } finally { stream.close(); }
        if (!temporary.renameTo(target)) throw new IOException("cannot rename trace");
    }

    // ---- Recovery ----

    /**
     * Closes the .partial files left by a killed process: drops a cut last line, appends a RECOVERED
     * footer and compresses. Files being recorded and files that are otherwise damaged are left alone.
     * @return the compressed files produced
     */
    public static List<File> recover(File directory) throws IOException {
        if (directory == null) throw new IllegalArgumentException("directory required");
        List<File> recovered = new ArrayList<File>();
        synchronized (ACTIVE) {
            for (File partial : list(directory)) {
                String name = partial.getName();
                if (!name.startsWith(PREFIX) || !name.endsWith(PARTIAL) || ACTIVE.contains(partial.getAbsolutePath())) continue;
                File done = new File(directory, name.substring(0, name.length() - PARTIAL.length()) + DONE);
                // The compressed file only appears once complete, so a leftover source is redundant.
                if (done.isFile()) { partial.delete(); continue; }
                if (recover(partial, done)) recovered.add(done);
            }
        }
        return Collections.unmodifiableList(recovered);
    }

    private static boolean recover(File partial, File done) throws IOException {
        MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
        Map<String, Object> counts = new LinkedHashMap<String, Object>();
        long seq = 0, t = 0, keep = 0;
        boolean closed = false;
        InputStream in = new BufferedInputStream(new FileInputStream(partial));
        try {
            ByteArrayOutputStream line = new ByteArrayOutputStream();
            int value;
            while ((value = in.read()) >= 0) {
                if (value != '\n') {
                    if (line.size() >= 1 << 20) return false;
                    line.write(value);
                    continue;
                }
                byte[] bytes = line.toByteArray();
                line.reset();
                Map<String, Object> record;
                try { record = TraceJson.decode(new String(bytes, "UTF-8")); }
                catch (IllegalArgumentException e) { return false; }
                if (closed || !Long.valueOf(seq).equals(record.get("seq"))) return false;
                Object rec = record.get("rec");
                if ("footer".equals(rec)) closed = true;
                else { digest.update(bytes); digest.update((byte) '\n'); }
                String counted = "in".equals(rec) ? "in:" + record.get("path") + "/" + record.get("id")
                        : "out".equals(rec) ? "out:" + record.get("kind") : null;
                if (counted != null) {
                    Long before = (Long) counts.get(counted);
                    counts.put(counted, Long.valueOf(before == null ? 1 : before.longValue() + 1));
                }
                if (record.get("t") instanceof Long) t = ((Long) record.get("t")).longValue();
                keep += bytes.length + 1;
                seq++;
            }
        } finally { in.close(); }
        if (seq == 0) return false;
        byte[] footer = null;
        if (!closed) {
            Map<String, Object> line = line("footer", t);
            line.put("seq", Long.valueOf(seq));
            line.put("end", "RECOVERED");
            line.put("complete", Boolean.FALSE);
            line.put("counts", counts);
            line.put("drops", new LinkedHashMap<String, Object>());
            line.put("sha256", TraceHex.encode(digest.digest()));
            footer = (TraceJson.encode(line) + "\n").getBytes("UTF-8");
        }
        InputStream source = new Prefix(new FileInputStream(partial), keep);
        try { compress(source, footer, done); }
        finally { source.close(); }
        partial.delete();
        return true;
    }

    /** The first {@code remaining} bytes of a stream. */
    private static final class Prefix extends java.io.FilterInputStream {
        private long remaining;
        Prefix(InputStream in, long remaining) { super(in); this.remaining = remaining; }
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (remaining <= 0) return -1;
            int count = super.read(buffer, offset, (int) Math.min(length, remaining));
            if (count > 0) remaining -= count;
            return count;
        }
    }

    private static File[] list(File directory) {
        File[] files = directory.listFiles();
        return files == null ? new File[0] : files;
    }
}
