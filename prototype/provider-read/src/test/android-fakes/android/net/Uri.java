package android.net;

public final class Uri {
    private final String text;
    private Uri(String value) { text = value; }
    public static Uri parse(String value) { return new Uri(value); }
    public String toString() { return text; }
}
