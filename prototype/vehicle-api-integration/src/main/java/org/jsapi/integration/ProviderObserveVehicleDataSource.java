package org.jsapi.integration;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;
import org.jsapi.provider.ProviderReader;
import org.jsapi.provider.observe.AndroidContentObserverSource;
import org.jsapi.provider.observe.ProviderObserver;

/** Registers one explicit ContentObserver candidate; changes trigger no query or data dump. */
final class ProviderObserveVehicleDataSource extends BaseVehicleDataSource {
    static final String VEHICLE_INFO_CHANGES = "provider.observe.vehicle_info.change_count";
    private final Context context;
    private ProviderObserver.Subscription subscription;
    private int changes;
    private boolean started;

    ProviderObserveVehicleDataSource(Context context) {
        super("provider-observe", new String[] { VEHICLE_INFO_CHANGES });
        this.context = context;
    }

    public synchronized void start() {
        if (started || getStatus().getState() == SourceStatus.State.CLOSED) return;
        started = true;
        try {
            ProviderObserver observer = new ProviderObserver(new AndroidContentObserverSource(
                    context.getContentResolver(), new Handler(Looper.getMainLooper())));
            subscription = observer.observe(ProviderReader.VEHICLE_INFO,
                    new ProviderObserver.Callback() {
                        public void onChange(boolean selfChange, String changedUri) {
                            int value;
                            synchronized (ProviderObserveVehicleDataSource.this) {
                                value = ++changes;
                            }
                            publish(SignalReading.available(VEHICLE_INFO_CHANGES,
                                    Integer.valueOf(value), null, "change notifications",
                                    getSourceId(), System.currentTimeMillis()));
                        }
                    });
            markReady("ContentObserver registered; notification delivery is unverified.");
        } catch (SecurityException e) {
            setStatus(SourceStatus.State.PERMISSION_DENIED, "PERMISSION_DENIED",
                    "Provider observer registration was denied.");
        } catch (Exception e) {
            setStatus(IntegrationErrors.sourceState(e), IntegrationErrors.code(e),
                    "Provider observer registration failed.");
        } catch (LinkageError e) {
            setStatus(IntegrationErrors.sourceState(e), IntegrationErrors.code(e),
                    "Android ContentObserver path is unavailable.");
        }
    }

    public synchronized SignalReading<?> readSignal(String signalId) {
        if (!supports(signalId)) return unsupported(signalId);
        if (changes > 0) return SignalReading.available(signalId, Integer.valueOf(changes),
                null, "change notifications", getSourceId(), System.currentTimeMillis());
        boolean registered = subscription != null && !subscription.isClosed();
        return state(signalId, registered ? SignalState.NOT_RECEIVED : SignalState.ERROR,
                registered ? "NO_CHANGE_NOTIFICATION" : "OBSERVER_NOT_REGISTERED",
                registered ? "Registered, but no URI change notification has arrived."
                        : "Provider observer is not registered.");
    }

    public synchronized void close() {
        if (getStatus().getState() == SourceStatus.State.CLOSED) return;
        if (subscription != null) {
            try { subscription.close(); }
            catch (Exception e) {
                setStatus(SourceStatus.State.ERROR, IntegrationErrors.code(e),
                        "Provider observer unregister failed.");
                return;
            }
            subscription = null;
        }
        setStatus(SourceStatus.State.CLOSED, null, null);
    }
}
