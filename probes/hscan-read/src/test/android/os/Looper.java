package android.os;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

public final class Looper {
    private static final ThreadLocal<Looper> CURRENT = new ThreadLocal<Looper>();
    private static final Looper MAIN = new Looper();

    private final BlockingQueue<Runnable> queue = new LinkedBlockingQueue<Runnable>();

    private Looper() {
        Thread thread = new Thread(new Runnable() {
            public void run() {
                CURRENT.set(Looper.this);
                while (true) {
                    try {
                        queue.take().run();
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }, "fake-main-looper");
        thread.setDaemon(true);
        thread.start();
    }

    public static Looper getMainLooper() { return MAIN; }

    public static Looper myLooper() { return CURRENT.get(); }

    boolean enqueue(Runnable action) {
        return action != null && queue.offer(action);
    }
}
