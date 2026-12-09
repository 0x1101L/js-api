package android.net;
public class LocalSocketAddress {
    public enum Namespace { ABSTRACT }
    public LocalSocketAddress(String name, Namespace namespace) {
        if (!"hscan_mux".equals(name) || namespace != Namespace.ABSTRACT) throw new AssertionError();
    }
}
