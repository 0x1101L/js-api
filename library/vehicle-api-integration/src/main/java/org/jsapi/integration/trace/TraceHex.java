package org.jsapi.integration.trace;

/** Lowercase hex without separators, matching the tester's raw snapshot. */
final class TraceHex {
    private TraceHex() { }

    static String encode(byte[] data) {
        StringBuilder out = new StringBuilder(data.length * 2);
        for (byte b : data) out.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
        return out.toString();
    }

    static byte[] decode(String text) {
        if ((text.length() & 1) != 0) throw new IllegalArgumentException("odd hex length");
        byte[] result = new byte[text.length() / 2];
        for (int i = 0; i < result.length; i++) {
            int high = Character.digit(text.charAt(i * 2), 16), low = Character.digit(text.charAt(i * 2 + 1), 16);
            if (high < 0 || low < 0) throw new IllegalArgumentException("not hex");
            result[i] = (byte) ((high << 4) | low);
        }
        return result;
    }
}
