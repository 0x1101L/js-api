package org.jsapi.integration.ipc;

import android.os.IBinder;
import android.os.RemoteException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jsapi.core.SignalListener;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SourceStatus;
import org.jsapi.core.Subscription;
import org.jsapi.core.VehicleApi;

/** Server-side Binder implementation which owns only the subscriptions it creates. */
final class ApiServiceBinder extends IVehicleApiService.Stub {
    private final VehicleApi api;
    private final Map<Integer, RemoteSubscription> subscriptions =
            new HashMap<Integer, RemoteSubscription>();
    private int nextSubscriptionId = 1;
    private boolean closed;

    ApiServiceBinder(VehicleApi api) {
        if (api == null) throw new IllegalArgumentException("api is required");
        this.api = api;
    }

    public void start() { api.start(); }
    public SignalReading<?> readSignal(String signalId) { return api.readSignal(signalId); }
    public SignalReading<?> getLatestSignal(String signalId) { return api.getLatestSignal(signalId); }
    public Collection<SourceStatus> getSourceStatuses() {
        return api.getSourceStatuses();
    }
    public SourceStatus getSourceStatus(String sourceId) {
        return api.getSourceStatus(sourceId);
    }

    public int subscribe(final String signalId, final ISignalListener listener)
            throws RemoteException {
        if (signalId == null || signalId.trim().length() == 0) {
            throw new IllegalArgumentException("signalId must not be empty");
        }
        if (listener == null || listener.asBinder() == null) {
            throw new IllegalArgumentException("listener binder is required");
        }
        final int id;
        final RemoteSubscription record;
        synchronized (this) {
            if (closed) throw new IllegalStateException("API service is closed");
            while (subscriptions.containsKey(Integer.valueOf(nextSubscriptionId))) {
                nextSubscriptionId = nextSubscriptionId == Integer.MAX_VALUE
                        ? 1 : nextSubscriptionId + 1;
            }
            id = nextSubscriptionId;
            nextSubscriptionId = nextSubscriptionId == Integer.MAX_VALUE
                    ? 1 : nextSubscriptionId + 1;
            record = new RemoteSubscription(id, listener);
            subscriptions.put(Integer.valueOf(id), record);
        }
        try {
            listener.asBinder().linkToDeath(record.deathRecipient, 0);
        } catch (RemoteException e) {
            removeRecord(record);
            throw e;
        } catch (RuntimeException localBinderDoesNotSupportDeath) {
            if (!listener.asBinder().isBinderAlive()) {
                removeRecord(record);
                throw new RemoteException("Signal listener binder is no longer alive");
            }
        }
        Subscription local;
        try {
            local = api.subscribe(signalId, new SignalListener() {
                public void onSignal(SignalReading<?> reading) {
                    try {
                        listener.onSignal(reading);
                    } catch (RemoteException deadClient) {
                        unsubscribe(id);
                    }
                }
            });
        } catch (RuntimeException failure) {
            removeRecord(record);
            throw failure;
        }
        synchronized (this) {
            if (!closed && subscriptions.get(Integer.valueOf(id)) == record) {
                record.localSubscription = local;
                return id;
            }
        }
        local.close();
        closeRecord(record);
        throw new RemoteException("API service closed during subscription");
    }

    public void unsubscribe(int subscriptionId) {
        RemoteSubscription record;
        synchronized (this) {
            record = subscriptions.remove(Integer.valueOf(subscriptionId));
        }
        closeRecord(record);
    }

    void shutdown() {
        List<RemoteSubscription> snapshot;
        synchronized (this) {
            if (closed) return;
            closed = true;
            snapshot = new ArrayList<RemoteSubscription>(subscriptions.values());
            subscriptions.clear();
        }
        RuntimeException firstFailure = null;
        for (RemoteSubscription record : snapshot) {
            try { closeRecord(record); }
            catch (RuntimeException failure) {
                if (firstFailure == null) firstFailure = failure;
            }
        }
        if (firstFailure != null) throw firstFailure;
    }

    private void removeRecord(RemoteSubscription record) {
        synchronized (this) {
            if (subscriptions.get(Integer.valueOf(record.id)) == record) {
                subscriptions.remove(Integer.valueOf(record.id));
            }
        }
        closeRecord(record);
    }

    private void closeRecord(RemoteSubscription record) {
        if (record == null) return;
        IBinder binder = record.listener.asBinder();
        try { binder.unlinkToDeath(record.deathRecipient, 0); }
        catch (RuntimeException ignored) { }
        Subscription local = record.localSubscription;
        if (local != null) local.close();
    }

    private final class RemoteSubscription {
        final int id;
        final ISignalListener listener;
        final IBinder.DeathRecipient deathRecipient;
        volatile Subscription localSubscription;

        RemoteSubscription(final int id, ISignalListener listener) {
            this.id = id;
            this.listener = listener;
            this.deathRecipient = new IBinder.DeathRecipient() {
                public void binderDied() { unsubscribe(id); }
            };
        }
    }
}
