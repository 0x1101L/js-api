package org.jsapi.integration.trace;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Small JSON codec for trace lines. The host has no usable org.json, so this stays dependency free.
 * Integers decode as Long, other numbers as Double; Float values always encode with a decimal point.
 */
final class TraceJson {
    private TraceJson() { }

    static String encode(Map<String, Object> value) {
        StringBuilder out = new StringBuilder();
        write(out, value);
        return out.toString();
    }

    private static void write(StringBuilder out, Object value) {
        if (value == null) out.append("null");
        else if (value instanceof String) string(out, (String) value);
        else if (value instanceof Boolean || value instanceof Integer || value instanceof Long) out.append(value);
        else if (value instanceof Float || value instanceof Double) {
            double number = ((Number) value).doubleValue();
            if (Double.isNaN(number) || Double.isInfinite(number)) throw new IllegalArgumentException("non-finite number");
            out.append(value);
        } else if (value instanceof Map) {
            out.append('{');
            String separator = "";
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                out.append(separator);
                string(out, (String) entry.getKey());
                out.append(':');
                write(out, entry.getValue());
                separator = ",";
            }
            out.append('}');
        } else if (value instanceof List) {
            out.append('[');
            String separator = "";
            for (Object item : (List<?>) value) { out.append(separator); write(out, item); separator = ","; }
            out.append(']');
        } else throw new IllegalArgumentException("unsupported value " + value.getClass());
    }

    private static void string(StringBuilder out, String value) {
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 0x20) out.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
            else out.append(c);
        }
        out.append('"');
    }

    /** Parses one object and rejects anything left over. */
    static Map<String, Object> decode(String text) {
        Parser parser = new Parser(text);
        Object value = parser.value(0);
        parser.space();
        if (parser.at != text.length() || !(value instanceof Map)) throw new IllegalArgumentException("not a JSON object");
        @SuppressWarnings("unchecked") Map<String, Object> result = (Map<String, Object>) value;
        return result;
    }

    private static final class Parser {
        private final String text;
        private int at;
        Parser(String text) { this.text = text; }

        void space() { while (at < text.length() && " \t\r\n".indexOf(text.charAt(at)) >= 0) at++; }

        private char next() {
            if (at >= text.length()) throw new IllegalArgumentException("unexpected end");
            return text.charAt(at++);
        }

        private boolean take(char expected) {
            space();
            if (at < text.length() && text.charAt(at) == expected) { at++; return true; }
            return false;
        }

        private void require(char expected) {
            if (!take(expected)) throw new IllegalArgumentException("expected " + expected + " at " + at);
        }

        Object value(int depth) {
            if (depth > 8) throw new IllegalArgumentException("nested too deeply");
            space();
            if (take('{')) {
                Map<String, Object> map = new LinkedHashMap<String, Object>();
                if (take('}')) return map;
                do {
                    require('"');
                    String key = string();
                    require(':');
                    if (map.containsKey(key)) throw new IllegalArgumentException("duplicate key " + key);
                    map.put(key, value(depth + 1));
                } while (take(','));
                require('}');
                return map;
            }
            if (take('[')) {
                List<Object> list = new ArrayList<Object>();
                if (take(']')) return list;
                do list.add(value(depth + 1)); while (take(','));
                require(']');
                return list;
            }
            if (take('"')) return string();
            if (text.startsWith("true", at)) { at += 4; return Boolean.TRUE; }
            if (text.startsWith("false", at)) { at += 5; return Boolean.FALSE; }
            if (text.startsWith("null", at)) { at += 4; return null; }
            int start = at;
            while (at < text.length() && "+-.eE0123456789".indexOf(text.charAt(at)) >= 0) at++;
            String number = text.substring(start, at);
            if (number.length() == 0) throw new IllegalArgumentException("unexpected character at " + start);
            if (number.indexOf('.') < 0 && number.indexOf('e') < 0 && number.indexOf('E') < 0) return Long.valueOf(number);
            return Double.valueOf(number);
        }

        private String string() {
            StringBuilder out = new StringBuilder();
            while (true) {
                char c = next();
                if (c == '"') return out.toString();
                if (c == '\\') {
                    c = next();
                    if (c == 'u') {
                        if (at + 4 > text.length()) throw new IllegalArgumentException("bad escape");
                        out.append((char) Integer.parseInt(text.substring(at, at + 4), 16));
                        at += 4;
                    } else if (c == 'n') out.append('\n');
                    else if (c == 't') out.append('\t');
                    else if (c == 'r') out.append('\r');
                    else if (c == '"' || c == '\\' || c == '/') out.append(c);
                    else throw new IllegalArgumentException("bad escape");
                } else out.append(c);
            }
        }
    }
}
