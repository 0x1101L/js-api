package org.jsapi.integration.trace;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Reads a plain or gzip trace. A missing footer or a cut last line is accepted as incomplete;
 * any other format violation, including a hash mismatch, is rejected.
 */
public final class TraceReader {
    public static final class Trace {
        public final Map<String, Object> header;
        /** Records between header and footer, in file order. */
        public final List<Map<String, Object>> records;
        /** Null when the trace was cut off. */
        public final Map<String, Object> footer;
        public final boolean complete;
        Trace(Map<String, Object> header, List<Map<String, Object>> records, Map<String, Object> footer) {
            this.header = header;
            this.records = Collections.unmodifiableList(records);
            this.footer = footer;
            this.complete = footer != null && Boolean.TRUE.equals(footer.get("complete"));
        }
    }

    private static final int MAX_BYTES = 128 << 20, MAX_LINE = 1 << 20;

    private TraceReader() { }

    public static Trace read(InputStream source) throws IOException {
        PushbackInputStream pushback = new PushbackInputStream(source, 2);
        int first = pushback.read(), second = first < 0 ? -1 : pushback.read();
        if (second >= 0) pushback.unread(second);
        if (first >= 0) pushback.unread(first);
        InputStream in = first == 0x1f && second == 0x8b ? new GZIPInputStream(pushback) : pushback;

        MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
        Map<String, Object> header = null, footer = null;
        List<Map<String, Object>> records = new ArrayList<Map<String, Object>>();
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0, seq = 0;
        int count;
        while ((count = in.read(buffer)) >= 0) {
            total += count;
            if (total > MAX_BYTES) throw new IOException("trace too large");
            for (int i = 0; i < count; i++) {
                if (buffer[i] != '\n') {
                    if (line.size() >= MAX_LINE) throw new IOException("line too long");
                    line.write(buffer[i]);
                    continue;
                }
                byte[] bytes = line.toByteArray();
                line.reset();
                if (footer != null) throw new IOException("data after footer");
                Map<String, Object> record;
                try { record = TraceJson.decode(new String(bytes, "UTF-8")); }
                catch (IllegalArgumentException e) { throw new IOException("bad line " + seq + ": " + e.getMessage()); }
                if (!Long.valueOf(seq).equals(record.get("seq"))) throw new IOException("sequence break at " + seq);
                Object rec = record.get("rec");
                if (header == null) {
                    if (!"header".equals(rec) || !TraceWriter.FORMAT.equals(record.get("format"))
                            || !Long.valueOf(TraceWriter.VERSION).equals(record.get("version")))
                        throw new IOException("not a version " + TraceWriter.VERSION + " frame trace");
                    header = record;
                } else if ("footer".equals(rec)) {
                    if (!TraceHex.encode(digest.digest()).equals(record.get("sha256"))) throw new IOException("hash mismatch");
                    footer = record;
                } else if ("in".equals(rec) || "out".equals(rec) || "conn".equals(rec) || "setting".equals(rec)
                        || "marker".equals(rec) || "gap".equals(rec)) {
                    records.add(record);
                } else throw new IOException("unknown record " + rec);
                if (footer == null) { digest.update(bytes); digest.update((byte) '\n'); }
                seq++;
            }
        }
        // An unterminated last line is a cut-off write; it is discarded.
        if (header == null) throw new IOException("missing header");
        if (footer != null && line.size() > 0) throw new IOException("data after footer");
        return new Trace(header, records, footer);
    }
}
