package org.jsapi.tappservice;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

/** Explicit, read-only Binder client for two verified TAppService getters. */
public final class TAppServiceReadClient {
    public interface Listener {
        void onConnected();
        void onDisconnected();
    }

    private static final String SERVICE_PACKAGE = "com.hkmc.telematics.service";
    private static final String SERVICE_CLASS =
            "com.hkmc.telematics.service.TAppService";
    private static final String DESCRIPTOR =
            "com.hkmc.telematics.service.ITAppService";
    private static final int TRANSACTION_GET_SERVICE_STATUS = 0x06;
    private static final int TRANSACTION_GET_GPS_TIME_STRING = 0x12;

    private final Context appContext;
    private final Listener listener;
    private final Object bindingLock = new Object();
    private ServiceConnection serviceConnection;
    private IBinder binder;
    private boolean bound;
    private boolean unbindPending;
    private long bindingGeneration;

    public TAppServiceReadClient(Context context, Listener listener) {
        if (context == null) throw new IllegalArgumentException("context is required");
        Context applicationContext = context.getApplicationContext();
        this.appContext = applicationContext == null ? context : applicationContext;
        this.listener = listener;
    }

    /** Binds only when explicitly called; it does not invoke a getter. */
    public boolean bind() {
        synchronized (bindingLock) {
            synchronized (this) {
                if (bound) return true;
                if (unbindPending) {
                    throw new IllegalStateException("previous service binding is still registered");
                }
                final long generation = ++bindingGeneration;
                serviceConnection = createServiceConnection(generation);
                Intent intent = new Intent();
                intent.setComponent(new ComponentName(SERVICE_PACKAGE, SERVICE_CLASS));
                bound = appContext.bindService(
                        intent, serviceConnection, Context.BIND_AUTO_CREATE);
                if (!bound) serviceConnection = null;
                return bound;
            }
        }
    }

    public synchronized boolean isConnected() {
        return binder != null;
    }

    /** Returns the service's internal status integer; its code meanings need device evidence. */
    public int readServiceStatus() throws RemoteException {
        return transactInt(TRANSACTION_GET_SERVICE_STATUS);
    }

    /** Returns the last GPS detail time string; it may be absent or stale. */
    public String readGpsTimeString() throws RemoteException {
        return transactString(TRANSACTION_GET_GPS_TIME_STRING);
    }

    /** Releases a prior binding. Calling this repeatedly is safe. */
    public void close() {
        synchronized (bindingLock) {
            ServiceConnection connectionToUnbind;
            synchronized (this) {
                if (!bound && !unbindPending) return;
                if (bound) {
                    bound = false;
                    binder = null;
                    unbindPending = true;
                }
                connectionToUnbind = serviceConnection;
            }
            appContext.unbindService(connectionToUnbind);
            synchronized (this) {
                if (serviceConnection == connectionToUnbind) {
                    serviceConnection = null;
                    unbindPending = false;
                }
            }
        }
    }

    private ServiceConnection createServiceConnection(final long generation) {
        return new ServiceConnection() {
            public void onServiceConnected(ComponentName name, IBinder service) {
                synchronized (TAppServiceReadClient.this) {
                    if (!bound || bindingGeneration != generation) return;
                    binder = service;
                }
                if (listener != null) listener.onConnected();
            }

            public void onServiceDisconnected(ComponentName name) {
                synchronized (TAppServiceReadClient.this) {
                    if (!bound || bindingGeneration != generation) return;
                    binder = null;
                }
                if (listener != null) listener.onDisconnected();
            }
        };
    }

    private int transactInt(int transactionCode) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            if (!requireBinder().transact(transactionCode, data, reply, 0)) {
                throw new RemoteException("TAppService did not handle read transaction");
            }
            reply.readException();
            return reply.readInt();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private String transactString(int transactionCode) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            if (!requireBinder().transact(transactionCode, data, reply, 0)) {
                throw new RemoteException("TAppService did not handle read transaction");
            }
            reply.readException();
            return reply.readString();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private synchronized IBinder requireBinder() throws RemoteException {
        if (binder == null) throw new RemoteException("TAppService is not connected");
        return binder;
    }
}
