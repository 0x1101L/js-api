package org.jsapi.integration;

import android.content.Context;
import org.jsapi.broadcast.BroadcastReadException;
import org.jsapi.broadcast.EngineIdleBroadcastReader;
import org.jsapi.broadcast.HscanDiagnosticBroadcastReader;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;

/** Read-only HSCAN diagnostic and engine-idle broadcast observers. */
final class BroadcastVehicleDataSource extends BaseVehicleDataSource {
    static final String DIAGNOSTIC_EVENT = "broadcast.hscan_diagnostic.latest";
    static final String ENGINE_IDLE_EVENT = "broadcast.engine_idle.latest";
    private final Context context;
    private HscanDiagnosticBroadcastReader diagnosticReader;
    private EngineIdleBroadcastReader engineIdleReader;
    private volatile SignalReading<?> lastDiagnostic;
    private volatile SignalReading<?> lastEngineIdle;
    private boolean started;
    private boolean diagnosticReady;
    private boolean engineIdleReady;

    BroadcastVehicleDataSource(Context context) {
        super("hscan-diagnostic-broadcast", new String[] { DIAGNOSTIC_EVENT, ENGINE_IDLE_EVENT });
        this.context = context;
    }

    public synchronized void start() {
        if (started || getStatus().getState() == SourceStatus.State.CLOSED) return;
        started = true;
        try {
            diagnosticReader = new HscanDiagnosticBroadcastReader(context,
                    new HscanDiagnosticBroadcastReader.Callback() {
                        public void onDiagnosticCompleted(
                                HscanDiagnosticBroadcastReader.DiagnosticResult result) {
                            PrototypeVehicleApiFactory.DiagnosticBroadcastEvent event =
                                    new PrototypeVehicleApiFactory.DiagnosticBroadcastEvent(result.result,
                                    result.type, result.notificationId);
                            SignalReading<?> reading = SignalReading.available(DIAGNOSTIC_EVENT,
                                    event, null, null, getSourceId(), System.currentTimeMillis());
                            lastDiagnostic = reading;
                            publish(reading);
                        }
                        public void onMalformedBroadcast() {
                            publish(state(DIAGNOSTIC_EVENT, SignalState.ERROR,
                                    "MALFORMED_BROADCAST", "Required extras are missing."));
                        }
                    });
            diagnosticReader.register();
            diagnosticReady = true;
        } catch (BroadcastReadException e) {
            if (e.getCause() instanceof SecurityException) {
                setStatus(SourceStatus.State.PERMISSION_DENIED, "PERMISSION_DENIED",
                        "Diagnostic receiver registration was denied.");
            }
        } catch (LinkageError e) {
            setStatus(IntegrationErrors.sourceState(e), IntegrationErrors.code(e),
                    "Diagnostic broadcast API is unavailable.");
        }
        try {
            engineIdleReader = new EngineIdleBroadcastReader(context,
                    new EngineIdleBroadcastReader.Callback() {
                        public void onEngineIdleNotification(int count) {
                            SignalReading<?> reading = SignalReading.available(ENGINE_IDLE_EVENT,
                                    Integer.valueOf(count), Integer.valueOf(count), null,
                                    getSourceId(), System.currentTimeMillis());
                            lastEngineIdle = reading;
                            publish(reading);
                        }
                        public void onMalformedBroadcast() {
                            publish(state(ENGINE_IDLE_EVENT, SignalState.ERROR,
                                    "MALFORMED_BROADCAST", "Notification count is missing or invalid."));
                        }
                    });
            engineIdleReader.register();
            engineIdleReady = true;
        } catch (BroadcastReadException e) {
            if (!diagnosticReady && e.getCause() instanceof SecurityException) {
                setStatus(SourceStatus.State.PERMISSION_DENIED, "PERMISSION_DENIED",
                        "Engine-idle receiver registration was denied.");
            }
        } catch (LinkageError e) {
            if (!diagnosticReady) setStatus(IntegrationErrors.sourceState(e),
                    IntegrationErrors.code(e), "Engine-idle broadcast API is unavailable.");
        }
        if (diagnosticReady || engineIdleReady) {
            if (diagnosticReady && engineIdleReady) {
                markReady("Both broadcast observers registered; senders and values are unauthenticated.");
            } else {
                setStatus(SourceStatus.State.ERROR, "PARTIAL_ACCESS",
                        "One broadcast observer registered; inspect per-signal states.");
            }
        } else if (getStatus().getState() == SourceStatus.State.INITIALIZING) {
            setStatus(SourceStatus.State.UNAVAILABLE, "REGISTER_FAILED",
                    "Broadcast observers did not register.");
        }
    }

    public SignalReading<?> readSignal(String signalId) {
        if (DIAGNOSTIC_EVENT.equals(signalId)) {
            return lastDiagnostic != null ? lastDiagnostic : state(signalId,
                    diagnosticReady ? SignalState.NOT_RECEIVED : SignalState.ERROR,
                    diagnosticReady ? "NO_BROADCAST" : "RECEIVER_NOT_REGISTERED",
                    "Diagnostic completion broadcast has not been observed.");
        }
        if (ENGINE_IDLE_EVENT.equals(signalId)) {
            return lastEngineIdle != null ? lastEngineIdle : state(signalId,
                    engineIdleReady ? SignalState.NOT_RECEIVED : SignalState.ERROR,
                    engineIdleReady ? "NO_BROADCAST" : "RECEIVER_NOT_REGISTERED",
                    "Engine-idle broadcast has not been observed.");
        }
        return unsupported(signalId);
    }

    public synchronized void close() {
        if (getStatus().getState() == SourceStatus.State.CLOSED) return;
        boolean failed = false;
        if (diagnosticReader != null) {
            try { diagnosticReader.unregister(); } catch (BroadcastReadException e) { failed = true; }
        }
        if (engineIdleReader != null) {
            try { engineIdleReader.unregister(); } catch (BroadcastReadException e) { failed = true; }
        }
        if (failed) setStatus(SourceStatus.State.ERROR, "UNREGISTER_FAILED",
                "One or more broadcast receiver removals failed.");
        else setStatus(SourceStatus.State.CLOSED, null, null);
    }

}
