package android.os;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

public final class Looper {
    private static final ThreadLocal<Looper> CURRENT = new ThreadLocal<Looper>();
    private static final Looper MAIN = new Looper();

    private static final Runnable QUIT = new Runnable() { public void run() { } };

    private final BlockingQueue<Runnable> queue = new LinkedBlockingQueue<Runnable>();

    private Looper(boolean prepared) { }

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

    public static void prepare() {
        if (CURRENT.get() != null) throw new RuntimeException("Only one Looper may be created per thread");
        CURRENT.set(new Looper(true));
    }

    public static void loop() {
        Looper looper = CURRENT.get();
        if (looper == null) throw new RuntimeException("No Looper; Looper.prepare() wasn't called on this thread.");
        while (true) {
            try {
                Runnable action = looper.queue.take();
                if (action == QUIT) return;
                action.run();
            } catch (InterruptedException ignored) { }
        }
    }

    public void quit() { queue.offer(QUIT); }

    boolean enqueue(Runnable action) {
        return action != null && queue.offer(action);
    }
}
