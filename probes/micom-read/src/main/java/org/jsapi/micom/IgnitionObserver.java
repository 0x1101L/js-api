package org.jsapi.micom;

import android.content.Context;
import com.hkmc.VehicleInfoManager;
import com.hkmc.bcm.BCMManager;
import com.hkmc.bcm.BCMPowerListener;

/** Observes the OEM ignition callback without assigning freshness to its value. */
public final class IgnitionObserver {
    public interface Callback {
        void onIgnitionChanged(boolean value);
    }

    private final BCMManager manager;
    private final Callback callback;
    private final BCMPowerListener listener;
    private boolean starting;
    private boolean started;
    private boolean needsRemoval;
    private boolean removing;
    private boolean closed;
    private Boolean lastValue;

    public IgnitionObserver(Context context, Callback callback) throws MicomReadException {
        if (context == null) {
            throw new MicomReadException(MicomReadException.Reason.INVALID_CONTEXT, null);
        }
        if (callback == null) throw new IllegalArgumentException("callback is required");
        Context appContext = context.getApplicationContext();
        if (appContext == null) appContext = context;
        try {
            VehicleInfoManager vehicle = VehicleInfoManager.getInstance(appContext);
            Object service = vehicle == null ? null : vehicle.getService(VehicleInfoManager.BCM_SERVICE);
            if (!(service instanceof BCMManager)) {
                throw new MicomReadException(MicomReadException.Reason.SERVICE_UNAVAILABLE, null);
            }
            manager = (BCMManager) service;
        } catch (RuntimeException e) {
            throw new MicomReadException(MicomReadException.Reason.SERVICE_UNAVAILABLE, e);
        } catch (LinkageError e) {
            throw new MicomReadException(MicomReadException.Reason.SERVICE_UNAVAILABLE, e);
        }
        this.callback = callback;
        listener = new BCMPowerListener() {
            @Override public void onIgnitionChanged(boolean value) {
                synchronized (IgnitionObserver.this) {
                    if (closed || !needsRemoval) return;
                    lastValue = Boolean.valueOf(value);
                }
                IgnitionObserver.this.callback.onIgnitionChanged(value);
            }
        };
    }

    /** Starts once. The OEM registration call returning does not establish signal delivery. */
    public void start() throws MicomReadException {
        synchronized (this) {
            if (closed) throw new MicomReadException(MicomReadException.Reason.CLIENT_CLOSED, null);
            if (started) return;
            if (starting || needsRemoval || removing) {
                throw new MicomReadException(MicomReadException.Reason.CALL_FAILED, null);
            }
            starting = true;
            needsRemoval = true;
        }
        RuntimeException failure = null;
        try {
            manager.addPowerListener(listener);
        } catch (RuntimeException e) {
            failure = e;
        }
        boolean cleanup;
        synchronized (this) {
            starting = false;
            cleanup = closed || failure != null;
            if (cleanup) removing = true;
            else started = true;
        }
        if (cleanup) {
            try {
                removeListener();
            } catch (MicomReadException e) {
                if (failure == null) throw e;
            }
        }
        if (failure != null) {
            throw new MicomReadException(MicomReadException.Reason.CALL_FAILED, failure);
        }
    }

    /** Null means no callback was received by this observer. */
    public synchronized Boolean getLastValue() {
        return lastValue;
    }

    /** Ends delivery and retries a failed unregister on a later call. */
    public void close() throws MicomReadException {
        synchronized (this) {
            closed = true;
            started = false;
            if (!needsRemoval || starting || removing) return;
            removing = true;
        }
        removeListener();
    }

    private void removeListener() throws MicomReadException {
        boolean removed = false;
        try {
            manager.removePowerListener(listener);
            removed = true;
        } catch (RuntimeException e) {
            throw new MicomReadException(MicomReadException.Reason.CALL_FAILED, e);
        } finally {
            synchronized (this) {
                if (removed) needsRemoval = false;
                removing = false;
            }
        }
    }


}
