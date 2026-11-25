package org.jsapi.integration.ipc;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.RemoteException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jsapi.core.SignalListener;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SourceStatus;
import org.jsapi.core.Subscription;
import org.jsapi.core.VehicleApi;

/** Consumer entry point for an in-process VehicleApi or an explicitly bound ApiService. */
public final class VehicleApiClient implements VehicleApi {
    /** Android delivers service connection changes on the main thread. */
    public interface ConnectionListener {
        void onConnected(VehicleApiClient client);
        void onDisconnected(VehicleApiClient client);
    }

    private final VehicleApi local;
    private final Context appContext;
    private final ServiceConnection connection;
    private final Set<ClientSubscription> subscriptions = new HashSet<ClientSubscription>();
    private IVehicleApiService remote;
    private boolean bound;
    private boolean closed;

    /** Creates a connected client that owns and closes the supplied implementation. */
    public VehicleApiClient(VehicleApi local) {
        if (local == null) throw new IllegalArgumentException("api must not be null");
        this.local = local;
        this.appContext = null;
        this.connection = null;
    }

    private VehicleApiClient(Context context, final ConnectionListener listener) {
        local = null;
        Context application = context.getApplicationContext();
        appContext = application == null ? context : application;
        connection = new ServiceConnection() {
            public void onServiceConnected(ComponentName name, IBinder binder) {
                synchronized (VehicleApiClient.this) {
                    if (closed) return;
                    remote = IVehicleApiService.Stub.asInterface(binder);
                }
                if (listener != null) listener.onConnected(VehicleApiClient.this);
            }

            public void onServiceDisconnected(ComponentName name) {
                synchronized (VehicleApiClient.this) {
                    if (closed) return;
                    remote = null;
                    for (ClientSubscription subscription : subscriptions) {
                        subscription.active = false;
                        subscription.detach = null;
                    }
                    subscriptions.clear();
                }
                if (listener != null) listener.onDisconnected(VehicleApiClient.this);
            }
        };
    }

    /** Initiates binding to an explicit service. Wait for isConnected() before calling the API. */
    public static VehicleApiClient bind(Context context, Intent service) {
        return bind(context, service, null);
    }

    /**
     * Initiates binding and reports connection changes. Reconnects require new subscriptions.
     * The caller controls when to start the API after connection.
     */
    public static VehicleApiClient bind(Context context, Intent service,
            ConnectionListener listener) {
        if (context == null) throw new IllegalArgumentException("context must not be null");
        if (service == null || service.getComponent() == null) {
            throw new IllegalArgumentException("service intent must specify a component");
        }
        VehicleApiClient client = new VehicleApiClient(context, listener);
        synchronized (client) {
            try {
                client.bound = client.appContext.bindService(service, client.connection,
                        Context.BIND_AUTO_CREATE);
                if (!client.bound) {
                    throw new IllegalStateException("Could not bind to Vehicle API service");
                }
            } finally {
                if (!client.bound) {
                    client.closed = true;
                    try { client.appContext.unbindService(client.connection); }
                    catch (IllegalArgumentException notRegistered) { }
                }
            }
        }
        return client;
    }

    public synchronized boolean isConnected() {
        return !closed && (local != null || remote != null);
    }

    public void start() {
        IVehicleApiService service = connectedService();
        try {
            if (local != null) local.start();
            else service.start();
        } catch (RemoteException failure) {
            throw remoteFailure(failure);
        }
    }

    public SignalReading<?> readSignal(String signalId) {
        IVehicleApiService service = connectedService();
        try {
            return local != null ? local.readSignal(signalId) : service.readSignal(signalId);
        } catch (RemoteException failure) {
            throw remoteFailure(failure);
        }
    }

    public SignalReading<?> getLatestSignal(String signalId) {
        IVehicleApiService service = connectedService();
        try {
            return local != null ? local.getLatestSignal(signalId) : service.getLatestSignal(signalId);
        } catch (RemoteException failure) {
            throw remoteFailure(failure);
        }
    }

    public Collection<SourceStatus> getSourceStatuses() {
        IVehicleApiService service = connectedService();
        try {
            return local != null ? local.getSourceStatuses() : service.getSourceStatuses();
        } catch (RemoteException failure) {
            throw remoteFailure(failure);
        }
    }

    public SourceStatus getSourceStatus(String sourceId) {
        IVehicleApiService service = connectedService();
        try {
            return local != null ? local.getSourceStatus(sourceId) : service.getSourceStatus(sourceId);
        } catch (RemoteException failure) {
            throw remoteFailure(failure);
        }
    }

    /**
     * Listener callbacks use the publishing thread in-process and a Binder thread across processes.
     * A callback already in flight may complete after the returned subscription closes.
     */
    public Subscription subscribe(String signalId, SignalListener listener) {
        if (listener == null) throw new IllegalArgumentException("listener must not be null");
        final IVehicleApiService service;
        final ClientSubscription handle = new ClientSubscription(listener);
        synchronized (this) {
            service = connectedService();
            subscriptions.add(handle);
        }
        Runnable detach;
        try {
            if (local != null) {
                final Subscription upstream = local.subscribe(signalId, handle);
                if (upstream.isClosed()) {
                    handle.close();
                    return handle;
                }
                detach = new Runnable() {
                    public void run() { upstream.close(); }
                };
            } else {
                final int id = service.subscribe(signalId, new ISignalListener.Stub() {
                    public void onSignal(SignalReading<?> reading) { handle.onSignal(reading); }
                });
                detach = new Runnable() {
                    public void run() {
                        try { service.unsubscribe(id); }
                        catch (RemoteException failure) { throw remoteFailure(failure); }
                    }
                };
            }
        } catch (RemoteException failure) {
            handle.close();
            throw remoteFailure(failure);
        } catch (RuntimeException failure) {
            handle.close();
            throw failure;
        }
        synchronized (this) {
            if (handle.active && !closed) {
                handle.detach = detach;
                return handle;
            }
        }
        detach.run();
        return handle;
    }

    public void close() {
        List<Runnable> detachments = new ArrayList<Runnable>();
        boolean unbind;
        synchronized (this) {
            if (closed) return;
            closed = true;
            remote = null;
            unbind = bound;
            bound = false;
            for (ClientSubscription handle : subscriptions) {
                handle.active = false;
                if (handle.detach != null) detachments.add(handle.detach);
                handle.detach = null;
            }
            subscriptions.clear();
        }
        RuntimeException firstFailure = null;
        try {
            for (Runnable detach : detachments) {
                try { detach.run(); }
                catch (RuntimeException failure) {
                    if (firstFailure == null) firstFailure = failure;
                }
            }
        } finally {
            if (unbind) appContext.unbindService(connection);
            if (local != null) local.close();
        }
        if (firstFailure != null) throw firstFailure;
    }

    private synchronized IVehicleApiService connectedService() {
        if (closed) throw new IllegalStateException("Vehicle API client is closed");
        if (local == null && remote == null) {
            throw new IllegalStateException("Vehicle API service is not connected");
        }
        return remote;
    }

    private static IllegalStateException remoteFailure(RemoteException failure) {
        return new IllegalStateException("Vehicle API service call failed", failure);
    }

    private final class ClientSubscription implements Subscription, SignalListener {
        private final SignalListener listener;
        private boolean active = true;
        private Runnable detach;

        ClientSubscription(SignalListener listener) { this.listener = listener; }

        public void onSignal(SignalReading<?> reading) {
            if (!isClosed()) listener.onSignal(reading);
        }

        public void close() {
            Runnable action;
            synchronized (VehicleApiClient.this) {
                if (!active) return;
                active = false;
                subscriptions.remove(this);
                action = detach;
                detach = null;
            }
            if (action != null) action.run();
        }

        public boolean isClosed() {
            synchronized (VehicleApiClient.this) { return !active; }
        }
    }
}
