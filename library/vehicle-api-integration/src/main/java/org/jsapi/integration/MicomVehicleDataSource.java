package org.jsapi.integration;

import android.content.Context;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;
import org.jsapi.micom.IgnitionObserver;
import org.jsapi.micom.MicomReadClient;
import org.jsapi.micom.MicomReadException;

/** MICOM speed getter/listener and BCM ignition listener integration. */
final class MicomVehicleDataSource extends BaseVehicleDataSource {
    static final String SPEED = "micom.speed";
    static final String SPEED_EVENT = "micom.speed_callback";
    static final String GEAR = "micom.gear_raw";
    static final String PARKING = "micom.parking";
    static final String IGNITION = "micom.ignition";

    private final Context context;
    private MicomReadClient speedClient;
    private IgnitionObserver ignitionObserver;
    private boolean started;
    private boolean speedReady;
    private boolean ignitionReady;
    private String speedErrorCode;
    private SignalState speedErrorState;
    private String ignitionErrorCode;
    private SignalState ignitionErrorState;
    private volatile SignalReading<?> lastSpeedEvent;
    private volatile SignalReading<?> lastGear;
    private volatile SignalReading<?> lastParking;
    private volatile SignalReading<?> lastIgnition;

    MicomVehicleDataSource(Context context) {
        super("micom-read", new String[] { SPEED, SPEED_EVENT, GEAR, PARKING, IGNITION });
        this.context = context;
    }

    public synchronized void start() {
        if (started || getStatus().getState() == SourceStatus.State.CLOSED) return;
        started = true;
        try {
            speedClient = new MicomReadClient(context, new MicomReadClient.Callback() {
                public void onSpeedChanged(int value) {
                    SignalReading<?> reading = SignalReading.available(SPEED_EVENT, Integer.valueOf(value),
                            Integer.valueOf(value), "km/h (legacy API label; vehicle unit unverified)",
                            getSourceId(), System.currentTimeMillis());
                    lastSpeedEvent = reading;
                    publish(reading);
                }
                public void onGearStatus(int value) {
                    SignalReading<?> reading = SignalReading.available(GEAR, Integer.valueOf(value),
                            Integer.valueOf(value), null, getSourceId(), System.currentTimeMillis());
                    lastGear = reading;
                    publish(reading);
                }
                public void onParkingStatus(boolean value) {
                    SignalReading<?> reading = SignalReading.available(PARKING, Boolean.valueOf(value),
                            Boolean.valueOf(value), null, getSourceId(), System.currentTimeMillis());
                    lastParking = reading;
                    publish(reading);
                }
            });
            speedClient.start();
            speedReady = true;
        } catch (MicomReadException e) {
            speedErrorCode = code(e);
            speedErrorState = signalState(e);
            setStatus(sourceState(e), code(e), "MICOM speed listener initialization failed.");
        } catch (LinkageError e) {
            speedErrorCode = IntegrationErrors.code(e);
            speedErrorState = IntegrationErrors.signalState(e);
            setStatus(IntegrationErrors.sourceState(e), IntegrationErrors.code(e),
                    "MICOM API is unavailable.");
        }
        try {
            ignitionObserver = new IgnitionObserver(context, new IgnitionObserver.Callback() {
                public void onIgnitionChanged(boolean value) {
                    SignalReading<?> reading = SignalReading.available(IGNITION,
                            Boolean.valueOf(value), Boolean.valueOf(value), null,
                            getSourceId(), System.currentTimeMillis());
                    lastIgnition = reading;
                    publish(reading);
                }
            });
            ignitionObserver.start();
            ignitionReady = true;
        } catch (MicomReadException e) {
            ignitionErrorCode = code(e);
            ignitionErrorState = signalState(e);
            if (!speedReady) setStatus(sourceState(e), code(e),
                    "MICOM ignition listener initialization failed.");
        } catch (LinkageError e) {
            ignitionErrorCode = IntegrationErrors.code(e);
            ignitionErrorState = IntegrationErrors.signalState(e);
            if (!speedReady) setStatus(IntegrationErrors.sourceState(e), IntegrationErrors.code(e),
                    "MICOM ignition API is unavailable.");
        }
        if (speedReady && ignitionReady) {
            markReady("MICOM and ignition listener registrations returned.");
        } else if (speedReady || ignitionReady) {
            setStatus(SourceStatus.State.ERROR, "PARTIAL_ACCESS",
                    "One MICOM listener path initialized; inspect per-signal states.");
        } else if (getStatus().getState() == SourceStatus.State.INITIALIZING) {
            setStatus(SourceStatus.State.UNAVAILABLE, "SERVICE_UNAVAILABLE",
                    "MICOM and ignition listener paths did not initialize.");
        }
    }

    public SignalReading<?> readSignal(String signalId) {
        if (!supports(signalId)) return unsupported(signalId);
        SignalReading<?> last = last(signalId);
        if (last != null) return last;
        if (SPEED.equals(signalId)) return readSpeedNow();
        boolean speedPath = GEAR.equals(signalId) || PARKING.equals(signalId)
                || SPEED_EVENT.equals(signalId);
        boolean ready = speedPath
                ? speedReady : ignitionReady;
        String errorCode = speedPath ? speedErrorCode : ignitionErrorCode;
        SignalState errorState = speedPath ? speedErrorState : ignitionErrorState;
        if (!ready && errorCode != null) {
            return state(signalId, errorState == null ? SignalState.ERROR : errorState,
                    errorCode, "Listener path did not initialize.");
        }
        return state(signalId, ready ? SignalState.NOT_RECEIVED : SignalState.ERROR,
                ready ? "NO_CALLBACK" : "SOURCE_UNAVAILABLE",
                ready ? "Listener is registered but has not delivered a value."
                        : "Listener path did not initialize.");
    }

    public synchronized void close() {
        if (getStatus().getState() == SourceStatus.State.CLOSED) return;
        boolean failed = false;
        if (ignitionObserver != null) {
            try { ignitionObserver.close(); }
            catch (MicomReadException e) { failed = true; }
        }
        if (speedClient != null) {
            try { speedClient.close(); }
            catch (MicomReadException e) { failed = true; }
        }
        if (failed) setStatus(SourceStatus.State.ERROR, "UNREGISTER_FAILED",
                "One or more listener removals failed.");
        else setStatus(SourceStatus.State.CLOSED, null, null);
    }

    private SignalReading<?> last(String signalId) {
        if (SPEED_EVENT.equals(signalId)) return lastSpeedEvent;
        if (GEAR.equals(signalId)) return lastGear;
        if (PARKING.equals(signalId)) return lastParking;
        if (IGNITION.equals(signalId)) return lastIgnition;
        return null;
    }

    private SignalReading<?> readSpeedNow() {
        MicomReadClient client = null;
        try {
            client = new MicomReadClient(context, new MicomReadClient.Callback() {
                public void onSpeedChanged(int value) { }
                public void onGearStatus(int value) { }
                public void onParkingStatus(boolean value) { }
            });
            MicomReadClient.SpeedReading value = client.readSpeedKmh();
            if (!value.available) return state(SPEED, SignalState.ERROR,
                    "OEM_SPEED_SENTINEL", "MICOM getter returned its documented error sentinel.");
            SignalReading<?> reading = SignalReading.available(SPEED, Integer.valueOf(value.speedKmh),
                    Integer.valueOf(value.speedKmh), "km/h (legacy API label; vehicle unit unverified)",
                    getSourceId(), System.currentTimeMillis());
            markReady("MICOM speed getter returned a value; value freshness is not established.");
            return reading;
        } catch (MicomReadException e) {
            return failure(SPEED, e);
        } catch (LinkageError e) {
            return failure(SPEED, e);
        } finally {
            if (client != null) {
                try { client.close(); } catch (MicomReadException ignored) { }
            }
        }
    }

    private SignalReading<?> failure(String signalId, Throwable failure) {
        String code = failure instanceof MicomReadException ? code((MicomReadException) failure)
                : IntegrationErrors.code(failure);
        SignalState state = failure instanceof MicomReadException
                && ((MicomReadException) failure).getReason() == MicomReadException.Reason.SERVICE_UNAVAILABLE
                        ? SignalState.NOT_RECEIVED : IntegrationErrors.signalState(failure);
        setStatus(state == SignalState.PERMISSION_DENIED ? SourceStatus.State.PERMISSION_DENIED
                : state == SignalState.NOT_RECEIVED ? SourceStatus.State.UNAVAILABLE
                : SourceStatus.State.ERROR, code, "MICOM getter call failed.");
        return state(signalId, state, code, "MICOM getter call failed.");
    }

    private static SourceStatus.State sourceState(MicomReadException failure) {
        return failure.getCause() instanceof SecurityException
                ? SourceStatus.State.PERMISSION_DENIED
                : failure.getReason() == MicomReadException.Reason.SERVICE_UNAVAILABLE
                        ? SourceStatus.State.UNAVAILABLE : SourceStatus.State.ERROR;
    }

    private static String code(MicomReadException failure) {
        return failure.getCause() instanceof SecurityException ? "PERMISSION_DENIED"
                : failure.getReason().name();
    }

    private static SignalState signalState(MicomReadException failure) {
        return failure.getCause() instanceof SecurityException
                ? SignalState.PERMISSION_DENIED
                : failure.getReason() == MicomReadException.Reason.SERVICE_UNAVAILABLE
                        ? SignalState.NOT_RECEIVED : SignalState.ERROR;
    }
}
