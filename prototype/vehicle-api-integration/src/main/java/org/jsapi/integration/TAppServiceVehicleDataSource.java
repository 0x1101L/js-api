package org.jsapi.integration;

import android.content.Context;
import android.os.RemoteException;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;
import org.jsapi.tappservice.TAppServiceReadClient;

/** Explicit read-only TAppService binding and the two existing Binder getters. */
final class TAppServiceVehicleDataSource extends BaseVehicleDataSource {
    static final String SERVICE_STATUS = "tappservice.service_status_raw";
    static final String GPS_TIME = "tappservice.gps_detail_time";
    private final Context context;
    private TAppServiceReadClient client;
    private volatile SignalReading<?> lastServiceStatus;
    private volatile SignalReading<?> lastGpsTime;
    private boolean started;

    TAppServiceVehicleDataSource(Context context) {
        super("tappservice-read", new String[] { SERVICE_STATUS, GPS_TIME });
        this.context = context;
    }

    public synchronized void start() {
        if (started || getStatus().getState() == SourceStatus.State.CLOSED) return;
        started = true;
        try {
            client = new TAppServiceReadClient(context, new TAppServiceReadClient.Listener() {
                public void onConnected() { readConnectedService(); }
                public void onDisconnected() {
                    setStatus(SourceStatus.State.UNAVAILABLE, "SERVICE_DISCONNECTED",
                            "TAppService disconnected after binding.");
                    publish(state(SERVICE_STATUS, SignalState.NOT_RECEIVED,
                            "SERVICE_DISCONNECTED", "TAppService disconnected."));
                    publish(state(GPS_TIME, SignalState.NOT_RECEIVED,
                            "SERVICE_DISCONNECTED", "TAppService disconnected."));
                }
            });
            if (!client.bind()) {
                setStatus(SourceStatus.State.UNAVAILABLE, "BIND_REJECTED",
                        "Android rejected the explicit TAppService binding.");
            } else {
                setStatus(SourceStatus.State.INITIALIZING, "WAITING_FOR_SERVICE",
                        "Binding requested; connection callback is pending.");
            }
        } catch (SecurityException e) {
            setStatus(SourceStatus.State.PERMISSION_DENIED, "PERMISSION_DENIED",
                    "TAppService binding was denied.");
        } catch (RuntimeException e) {
            setStatus(IntegrationErrors.sourceState(e), IntegrationErrors.code(e),
                    "TAppService binding failed.");
        } catch (LinkageError e) {
            setStatus(IntegrationErrors.sourceState(e), IntegrationErrors.code(e),
                    "Binder API is unavailable.");
        }
    }

    public SignalReading<?> readSignal(String signalId) {
        if (SERVICE_STATUS.equals(signalId)) {
            return lastServiceStatus != null ? lastServiceStatus : pendingOrFailure(signalId);
        }
        if (GPS_TIME.equals(signalId)) {
            return lastGpsTime != null ? lastGpsTime : pendingOrFailure(signalId);
        }
        return unsupported(signalId);
    }

    private SignalReading<?> pendingOrFailure(String signalId) {
        SourceStatus current = getStatus();
        if (current.getState() == SourceStatus.State.PERMISSION_DENIED) {
            return state(signalId, SignalState.PERMISSION_DENIED,
                    current.getErrorCode(), "TAppService binding was denied.");
        }
        if (current.getState() == SourceStatus.State.ERROR) {
            return state(signalId, SignalState.ERROR, current.getErrorCode(),
                    "TAppService binding or read failed.");
        }
        if (current.getState() == SourceStatus.State.UNAVAILABLE) {
            return state(signalId, SignalState.NOT_RECEIVED, current.getErrorCode(),
                    "TAppService did not become available.");
        }
        return state(signalId, SignalState.NOT_RECEIVED, "BIND_OR_READ_PENDING",
                "No Binder result has been received.");
    }

    public synchronized void close() {
        if (getStatus().getState() == SourceStatus.State.CLOSED) return;
        if (client != null) {
            try { client.close(); }
            catch (RuntimeException e) {
                setStatus(IntegrationErrors.sourceState(e), IntegrationErrors.code(e),
                        "TAppService unbind failed.");
                return;
            }
        }
        setStatus(SourceStatus.State.CLOSED, null, null);
    }

    private void readConnectedService() {
        Thread reader = new Thread(new Runnable() {
            public void run() {
                TAppServiceReadClient current;
                synchronized (TAppServiceVehicleDataSource.this) { current = client; }
                if (current == null) return;
                try {
                    int status = current.readServiceStatus();
                    SignalReading<?> statusReading = SignalReading.available(SERVICE_STATUS,
                            Integer.valueOf(status), Integer.valueOf(status), null,
                            getSourceId(), System.currentTimeMillis());
                    String gpsTime = current.readGpsTimeString();
                    SignalReading<?> gpsReading = gpsTime == null
                            ? state(GPS_TIME, SignalState.NOT_RECEIVED, "NULL_RESULT",
                                    "Binder returned no GPS-time string.")
                            : SignalReading.available(GPS_TIME, gpsTime, null, null,
                                    getSourceId(), System.currentTimeMillis());
                    lastServiceStatus = statusReading;
                    lastGpsTime = gpsReading;
                    markReady("Both read-only Binder transactions returned.");
                    publish(statusReading);
                    publish(gpsReading);
                } catch (RemoteException e) {
                    String code = IntegrationErrors.code(e);
                    setStatus(SourceStatus.State.ERROR, code,
                            "TAppService read transaction failed.");
                    publish(state(SERVICE_STATUS, SignalState.ERROR, code,
                            "TAppService read transaction failed."));
                    publish(state(GPS_TIME, SignalState.ERROR, code,
                            "TAppService read transaction failed."));
                } catch (RuntimeException e) {
                    String code = IntegrationErrors.code(e);
                    setStatus(IntegrationErrors.sourceState(e), code,
                            "TAppService read transaction failed.");
                    publish(state(SERVICE_STATUS, IntegrationErrors.signalState(e), code,
                            "TAppService read transaction failed."));
                    publish(state(GPS_TIME, IntegrationErrors.signalState(e), code,
                            "TAppService read transaction failed."));
                }
            }
        }, "js-api-tappservice-read");
        reader.setDaemon(true);
        reader.start();
    }
}
