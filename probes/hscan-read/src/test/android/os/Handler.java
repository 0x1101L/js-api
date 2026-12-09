package android.os;

public final class Handler {
    private final Looper looper;

    public Handler() {
        looper = Looper.myLooper();
        if (looper == null) {
            throw new RuntimeException("Can't create handler inside thread that has not called Looper.prepare()");
        }
    }

    public Handler(Looper looper) {
        if (looper == null) throw new IllegalArgumentException("looper is required");
        this.looper = looper;
    }

    public boolean post(Runnable action) { return looper.enqueue(action); }

    public Looper getLooper() { return looper; }
}
