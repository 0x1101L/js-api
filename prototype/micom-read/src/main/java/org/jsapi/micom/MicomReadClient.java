package org.jsapi.micom;

import android.content.Context;
import com.hkmc.micom.VehicleInfoListener;
import com.hkmc.micom.VehicleInfoManager;

/** Read-only adapter for the JS automotive MICOM API. */
public final class MicomReadClient {
    public interface Callback {
        void onSpeedChanged(int speed);
        void onGearStatus(int gear);
        void onParkingStatus(boolean parking);
    }

    private final VehicleInfoManager manager;
    private final Callback callback;
    private final VehicleInfoListener listener;
    private boolean started;
    private boolean starting;
    private boolean needsRemoval;
    private boolean removing;
    private boolean closed;
    private Integer lastSpeed;

    public MicomReadClient(Context context, Callback callback)
            throws MicomReadException {
        if (context == null) {
            throw new MicomReadException(
                    MicomReadException.Reason.INVALID_CONTEXT, null);
        }
        if (callback == null) {
            throw new IllegalArgumentException("callback is required");
        }

        this.callback = callback;
        Context appContext = context.getApplicationContext();
        if (appContext == null) {
            appContext = context;
        }

        try {
            manager = new VehicleInfoManager(appContext);
        } catch (IllegalArgumentException e) {
            throw new MicomReadException(
                    MicomReadException.Reason.SERVICE_UNAVAILABLE, e);
        } catch (SecurityException e) {
            throw new MicomReadException(
                    MicomReadException.Reason.SERVICE_UNAVAILABLE, e);
        } catch (LinkageError e) {
            throw new MicomReadException(
                    MicomReadException.Reason.SERVICE_UNAVAILABLE, e);
        }

        listener = new VehicleInfoListener() {
            @Override
            public void onVehicleSpeedChanged(int speed) {
                Callback current;
                synchronized (MicomReadClient.this) {
                    current = closed ? null : MicomReadClient.this.callback;
                    if (current != null) lastSpeed = Integer.valueOf(speed);
                }
                if (current != null) {
                    current.onSpeedChanged(speed);
                }
            }

            @Override
            public void onGearStatus(int gear) {
                Callback current = callbackIfOpen();
                if (current != null) {
                    current.onGearStatus(gear);
                }
            }

            @Override
            public void onParkingStatus(boolean parking) {
                Callback current = callbackIfOpen();
                if (current != null) {
                    current.onParkingStatus(parking);
                }
            }
        };
    }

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
            manager.addListener(listener);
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

    /**
     * Reads the OEM speed cache. The unit and freshness of the returned value
     * are not verified for the target vehicle; nonnegative only means the OEM
     * getter did not return its documented error sentinel.
     */
    public synchronized SpeedReading readSpeedKmh() throws MicomReadException {
        ensureOpen();
        try {
            int speed = manager.getVehicleSpeed();
            return new SpeedReading(speed, speed >= 0);
        } catch (RuntimeException e) {
            throw new MicomReadException(MicomReadException.Reason.CALL_FAILED, e);
        }
    }

    /** Last callback value, or null until this client receives a speed callback. */
    public synchronized Integer getLastSpeedRaw() {
        return lastSpeed;
    }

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
            manager.removeListener(listener);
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

    private void ensureOpen() throws MicomReadException {
        if (closed) {
            throw new MicomReadException(MicomReadException.Reason.CLIENT_CLOSED, null);
        }
    }

    private synchronized Callback callbackIfOpen() {
        return closed ? null : callback;
    }

    public static final class SpeedReading {
        /** Legacy field name; the value's unit is not verified for the vehicle. */
        public final int speedKmh;
        /** True means the integer was nonnegative; freshness and validity are unverified. */
        public final boolean available;

        private SpeedReading(int speedKmh, boolean available) {
            this.speedKmh = speedKmh;
            this.available = available;
        }
    }
}
