package org.jsapi.hscan;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.hkmc.telematics.hscan.tm_interface.TM_HSCANAdapter;
import com.hkmc.telematics.hscan.tm_interface.milListener.HSMILListener;
import com.hkmc.telematics.hscan.tm_interface.milListener.HSMILStatus;
import java.util.concurrent.CountDownLatch;

/** Observes the JS app's HSCAN MIL callback and preserves the low-fuel byte code. */
public final class HscanMilStatusObserver {
    public interface Callback {
        void onLowFuelStatusRaw(byte value);
    }

    public interface EngineMilCallback {
        void onEngineMilStatusRaw(byte value);
    }

    private final TM_HSCANAdapter adapter;
    private final Context context;
    private final Callback callback;
    private final EngineMilCallback engineMilCallback;
    private HSMILListener listener;
    private boolean starting;
    private boolean started;
    private boolean needsRemoval;
    private boolean removing;
    private boolean closed;
    private Byte lastValue;
    private Byte lastEngineMilValue;

    public HscanMilStatusObserver(TM_HSCANAdapter adapter, Context context, Callback callback) {
        this(adapter, context, callback, null);
    }

    HscanMilStatusObserver(TM_HSCANAdapter adapter, Context context, Callback callback,
            EngineMilCallback engineMilCallback) {
        if (adapter == null) throw new IllegalArgumentException("adapter is required");
        if (context == null) throw new IllegalArgumentException("context is required");
        if (callback == null) throw new IllegalArgumentException("callback is required");
        this.adapter = adapter;
        this.context = context;
        this.callback = callback;
        this.engineMilCallback = engineMilCallback;
    }

    private HSMILListener createListener() {
        return new HSMILListener() {
            @Override public void onNotiMILStatus(HSMILStatus status) {
                if (status == null) return;
                byte value = status.getLowFuelStatus();
                Byte engineMilValue = HscanMilStatusObserver.this.engineMilCallback == null
                        ? null : Byte.valueOf(status.getEMSMILStatus());
                synchronized (HscanMilStatusObserver.this) {
                    if (closed || !needsRemoval) return;
                    lastValue = Byte.valueOf(value);
                    if (engineMilValue != null) lastEngineMilValue = engineMilValue;
                }
                RuntimeException callbackFailure = null;
                try {
                    HscanMilStatusObserver.this.callback.onLowFuelStatusRaw(value);
                } catch (RuntimeException e) {
                    callbackFailure = e;
                }
                try {
                    if (HscanMilStatusObserver.this.engineMilCallback != null) {
                        HscanMilStatusObserver.this.engineMilCallback
                                .onEngineMilStatusRaw(engineMilValue.byteValue());
                    }
                } catch (RuntimeException e) {
                    if (callbackFailure == null) callbackFailure = e;
                }
                if (callbackFailure != null) throw callbackFailure;
            }
        };
    }

    /**
     * Starts once. Listener creation runs synchronously on the main looper because the HMD5
     * listener creates a default Handler bound to the creating thread. Registration then runs
     * on the caller thread; a returning registration call does not establish signal delivery.
     */
    public void start() throws HscanReadException {
        synchronized (this) {
            if (closed) throw new HscanReadException(HscanReadException.Reason.CLIENT_CLOSED, null);
            if (started) return;
            if (starting || needsRemoval || removing) {
                throw new HscanReadException(HscanReadException.Reason.CALL_FAILED, null);
            }
            starting = true;
        }
        RuntimeException failure = null;
        try {
            runOnMainLooper(new Runnable() {
                public void run() {
                    synchronized (HscanMilStatusObserver.this) {
                        if (closed) return;
                        if (listener == null) listener = createListener();
                    }
                }
            });
            HSMILListener listenerToRegister;
            synchronized (this) {
                listenerToRegister = closed ? null : listener;
                if (listenerToRegister != null) needsRemoval = true;
            }
            if (listenerToRegister != null) {
                adapter.addMILStatusListener(context, listenerToRegister);
            }
        } catch (RuntimeException e) {
            failure = e;
        }
        boolean cleanup;
        boolean removeAfterStart;
        synchronized (this) {
            starting = false;
            cleanup = closed || failure != null;
            if (cleanup) {
                removeAfterStart = needsRemoval;
                if (removeAfterStart) removing = true;
            } else {
                removeAfterStart = false;
                started = true;
            }
        }
        if (cleanup && removeAfterStart) {
            try {
                removeListener();
            } catch (HscanReadException e) {
                if (failure == null) throw e;
            }
        }
        if (failure != null) throw new HscanReadException(HscanReadException.Reason.CALL_FAILED, failure);
    }

    /** Null means this observer has not received a callback. */
    public synchronized Byte getLastValueRaw() {
        return lastValue;
    }

    /** Null means this observer has not received a callback. */
    public synchronized Byte getLastEngineMilStatusRaw() {
        return lastEngineMilValue;
    }

    /** Stops delivery and permits a later close call to retry failed removal. */
    public void close() throws HscanReadException {
        synchronized (this) {
            closed = true;
            started = false;
            if (!needsRemoval || starting || removing) return;
            removing = true;
        }
        removeListener();
    }

    private void removeListener() throws HscanReadException {
        boolean removed = false;
        try {
            adapter.removeMILStatusListener(listener);
            removed = true;
        } catch (RuntimeException e) {
            throw new HscanReadException(HscanReadException.Reason.CALL_FAILED, e);
        } finally {
            synchronized (this) {
                if (removed) needsRemoval = false;
                removing = false;
            }
        }
    }

    private static void runOnMainLooper(final Runnable action) {
        Looper mainLooper = Looper.getMainLooper();
        if (mainLooper == null) {
            throw new IllegalStateException("Main looper is unavailable.");
        }
        if (Looper.myLooper() == mainLooper) {
            action.run();
            return;
        }

        final CountDownLatch completed = new CountDownLatch(1);
        final Throwable[] failure = new Throwable[1];
        Handler handler = new Handler(mainLooper);
        boolean posted = handler.post(new Runnable() {
            public void run() {
                try {
                    action.run();
                } catch (RuntimeException e) {
                    failure[0] = e;
                } catch (LinkageError e) {
                    failure[0] = new IllegalStateException("HSCAN listener API is unavailable.", e);
                } catch (Error e) {
                    failure[0] = e;
                } finally {
                    completed.countDown();
                }
            }
        });
        if (!posted) throw new IllegalStateException("Main looper rejected HSCAN listener work.");
        boolean interrupted = false;
        while (true) {
            try {
                completed.await();
                break;
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        if (failure[0] instanceof RuntimeException) {
            throw (RuntimeException) failure[0];
        }
        if (failure[0] instanceof Error) throw (Error) failure[0];
    }
}
