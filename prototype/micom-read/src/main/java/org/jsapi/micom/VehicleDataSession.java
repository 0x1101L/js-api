package org.jsapi.micom;

import android.content.Context;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/** An explicitly owned, in-process collection session for two independent callbacks. */
public final class VehicleDataSession {
    public enum Phase { IDLE, WAITING, RECEIVED, ERROR, CLOSED }

    public static final class Signal<T> {
        public final Phase phase;
        public final T rawValue;
        public final MicomReadException error;
        public final MicomReadException closeError;

        private Signal(Phase phase, T rawValue, MicomReadException error) {
            this(phase, rawValue, error, null);
        }

        private Signal(Phase phase, T rawValue, MicomReadException error, MicomReadException closeError) {
            this.phase = phase;
            this.rawValue = rawValue;
            this.error = error;
            this.closeError = closeError;
        }
    }

    public static final class Snapshot {
        public final Signal<Boolean> ignition;
        public final Signal<Integer> speed;

        private Snapshot(Signal<Boolean> ignition, Signal<Integer> speed) {
            this.ignition = ignition;
            this.speed = speed;
        }
    }

    public interface Listener {
        void onChanged(Snapshot snapshot);
    }

    public final class Subscription {
        private final Listener listener;
        private volatile boolean active = true;

        private Subscription(Listener listener) { this.listener = listener; }

        public void close() {
            active = false;
            synchronized (VehicleDataSession.this) {
                if (!closing) {
                    worker.execute(new Runnable() {
                        public void run() { subscribers.remove(Subscription.this); }
                    });
                }
            }
        }
    }

    private final Context context;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "vehicle-data-session");
            thread.setDaemon(true);
            return thread;
        }
    });
    private final List<Subscription> subscribers = new ArrayList<Subscription>();
    private volatile Snapshot snapshot = new Snapshot(
            new Signal<Boolean>(Phase.IDLE, null, null),
            new Signal<Integer>(Phase.IDLE, null, null));
    private volatile boolean closing;
    private boolean startRequested;
    private IgnitionObserver ignitionObserver;
    private MicomReadClient speedClient;

    public VehicleDataSession(Context context) {
        if (context == null) throw new IllegalArgumentException("context is required");
        Context appContext = context.getApplicationContext();
        this.context = appContext == null ? context : appContext;
    }

    /** Returns the latest published immutable state without starting collection. */
    public Snapshot getSnapshot() { return snapshot; }

    /** The initial snapshot and subsequent changes are delivered serially on the session thread. */
    public synchronized Subscription subscribe(Listener listener) {
        if (listener == null) throw new IllegalArgumentException("listener is required");
        if (closing) throw new IllegalStateException("session is closing");
        final Subscription subscription = new Subscription(listener);
        worker.execute(new Runnable() {
            public void run() {
                if (subscription.active) {
                    subscribers.add(subscription);
                    deliver(subscription, snapshot);
                }
            }
        });
        return subscription;
    }

    /** Starts each source once, independently. Completion is reported through snapshots. */
    public synchronized void start() {
        if (closing) throw new IllegalStateException("session is closing");
        if (startRequested) return;
        startRequested = true;
        worker.execute(new Runnable() {
            public void run() {
                if (closing) return;
                startIgnition();
                if (!closing) startSpeed();
            }
        });
    }

    private void startIgnition() {
        try {
            ignitionObserver = new IgnitionObserver(context, new IgnitionObserver.Callback() {
                public void onIgnitionChanged(final boolean value) {
                    enqueueIgnition(value);
                }
            });
            ignitionObserver.start();
            setIgnition(new Signal<Boolean>(Phase.WAITING, null, null));
        } catch (MicomReadException e) {
            setIgnition(new Signal<Boolean>(Phase.ERROR, null, e));
        }
    }

    private void startSpeed() {
        try {
            speedClient = new MicomReadClient(context, new MicomReadClient.Callback() {
                public void onSpeedChanged(int value) { enqueueSpeed(value); }
                public void onGearStatus(int value) { }
                public void onParkingStatus(boolean value) { }
            });
            speedClient.start();
            setSpeed(new Signal<Integer>(Phase.WAITING, null, null));
        } catch (MicomReadException e) {
            setSpeed(new Signal<Integer>(Phase.ERROR, null, e));
        }
    }

    private synchronized void enqueueIgnition(final boolean value) {
        if (closing) return;
        worker.execute(new Runnable() {
            public void run() {
                if (!closing && (snapshot.ignition.phase == Phase.WAITING
                        || snapshot.ignition.phase == Phase.RECEIVED)) {
                    setIgnition(new Signal<Boolean>(Phase.RECEIVED, Boolean.valueOf(value), null));
                }
            }
        });
    }

    private synchronized void enqueueSpeed(final int value) {
        if (closing) return;
        worker.execute(new Runnable() {
            public void run() {
                if (!closing && (snapshot.speed.phase == Phase.WAITING
                        || snapshot.speed.phase == Phase.RECEIVED)) {
                    setSpeed(new Signal<Integer>(Phase.RECEIVED, Integer.valueOf(value), null));
                }
            }
        });
    }

    /** Requests asynchronous shutdown. Repeated calls retry failed source cleanup. */
    public synchronized void close() {
        closing = true;
        if (worker.isShutdown()) return;
        worker.execute(new Runnable() {
            public void run() { closeSources(); }
        });
    }

    private void closeSources() {
        MicomReadException ignitionError = null;
        MicomReadException speedError = null;
        if (ignitionObserver != null) {
            try { ignitionObserver.close(); ignitionObserver = null; }
            catch (MicomReadException e) { ignitionError = e; }
        }
        if (speedClient != null) {
            try { speedClient.close(); speedClient = null; }
            catch (MicomReadException e) { speedError = e; }
        }
        Signal<Boolean> ignition = new Signal<Boolean>(Phase.CLOSED,
                snapshot.ignition.rawValue, snapshot.ignition.error, ignitionError);
        Signal<Integer> speed = new Signal<Integer>(Phase.CLOSED,
                snapshot.speed.rawValue, snapshot.speed.error, speedError);
        publish(new Snapshot(ignition, speed));
        if (ignitionError == null && speedError == null) {
            subscribers.clear();
            synchronized (this) { worker.shutdown(); }
        }
    }

    private void setIgnition(Signal<Boolean> value) {
        publish(new Snapshot(value, snapshot.speed));
    }

    private void setSpeed(Signal<Integer> value) {
        publish(new Snapshot(snapshot.ignition, value));
    }

    private void publish(Snapshot value) {
        snapshot = value;
        for (Subscription subscription : subscribers) deliver(subscription, value);
    }

    private void deliver(Subscription subscription, Snapshot value) {
        if (!subscription.active) return;
        try { subscription.listener.onChanged(value); }
        catch (RuntimeException ignored) { /* Other subscribers still receive the state. */ }
    }
}
