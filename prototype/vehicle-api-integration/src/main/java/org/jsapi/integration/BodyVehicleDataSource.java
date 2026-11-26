package org.jsapi.integration;

import android.content.Context;
import android.content.pm.PackageManager;
import java.lang.reflect.Method;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;

/** Checks a historical door-callback candidate without claiming an HMD5 registration contract. */
final class BodyVehicleDataSource extends BaseVehicleDataSource {
    static final String DOOR_CALLBACK = VehicleSignalIds.BODY_DOOR_CALLBACK;
    static final String TRUNK_STATE = VehicleSignalIds.BODY_TRUNK_STATE;
    static final String HOOD_STATE = VehicleSignalIds.BODY_HOOD_STATE;
    static final String AIRBAG_RAW = VehicleSignalIds.BODY_AIRBAG_RAW;

    // Historical candidate; HMD5 image membership and external access are unverified.
    private static final String VRM_PACKAGE = "com.hkmc.telematics.apps.Vrm.main";
    private static final String DOOR_CALLBACK_CLASS =
            "com.hkmc.telematics.apps.Vrm.rsa.RsaPowerManager$2";

    private final Context context;
    private boolean started;

    BodyVehicleDataSource(Context context) {
        super("body-bcm", new String[] { DOOR_CALLBACK, TRUNK_STATE, HOOD_STATE, AIRBAG_RAW });
        if (context == null) throw new IllegalArgumentException("context is required");
        this.context = context;
    }

    public synchronized void start() {
        if (started || getStatus().getState() == SourceStatus.State.CLOSED) return;
        started = true;
        try {
            Context vrmContext = context.createPackageContext(
                    VRM_PACKAGE, Context.CONTEXT_INCLUDE_CODE);
            ClassLoader loader = vrmContext.getClassLoader();
            Class<?> callback = Class.forName(DOOR_CALLBACK_CLASS, false, loader);
            Method doorChanged = callback.getDeclaredMethod(
                    "onDoorStateChanged", Integer.TYPE, Integer.TYPE);
            if (doorChanged.getReturnType() != Void.TYPE) {
                setStatus(SourceStatus.State.UNAVAILABLE, "API_MISMATCH",
                        "The visible candidate door callback has an unexpected return type.");
                return;
            }
            setStatus(SourceStatus.State.UNAVAILABLE, "SERVICE_UNAVAILABLE",
                    "The JS door callback class is visible, but no verified external "
                    + "BCM listener registration path is available.");
        } catch (PackageManager.NameNotFoundException e) {
            setStatus(SourceStatus.State.UNAVAILABLE, "SERVICE_UNAVAILABLE",
                    "The JS vehicle management application package is not installed or visible.");
        } catch (ClassNotFoundException e) {
            setStatus(SourceStatus.State.UNAVAILABLE, "SERVICE_UNAVAILABLE",
                    "The candidate door callback class is not visible to this app.");
        } catch (NoSuchMethodException e) {
            setStatus(SourceStatus.State.UNAVAILABLE, "API_MISMATCH",
                    "The visible candidate door callback does not match the recorded signature.");
        } catch (SecurityException e) {
            setStatus(SourceStatus.State.PERMISSION_DENIED, "PERMISSION_DENIED",
                    "Package code inspection was denied by Android.");
        } catch (LinkageError e) {
            setStatus(SourceStatus.State.UNAVAILABLE, "API_MISMATCH",
                    "The vehicle management package has an incompatible or incomplete runtime dependency.");
        } catch (RuntimeException e) {
            setStatus(IntegrationErrors.sourceState(e), IntegrationErrors.code(e),
                    "The JS body surface probe failed.");
        }
    }

    public SignalReading<?> readSignal(String signalId) {
        if (!supports(signalId)) return unsupported(signalId);
        if (TRUNK_STATE.equals(signalId) || HOOD_STATE.equals(signalId)
                || AIRBAG_RAW.equals(signalId)) {
            return state(signalId, SignalState.UNSUPPORTED, "API_MISMATCH",
                    "No HMD5 image-backed consumer signature for this body signal is verified.");
        }
        return doorSignal();
    }

    public synchronized void close() {
        if (getStatus().getState() != SourceStatus.State.CLOSED) {
            setStatus(SourceStatus.State.CLOSED, null, null);
        }
    }

    private SignalReading<?> doorSignal() {
        SourceStatus status = getStatus();
        if (status.getState() == SourceStatus.State.CLOSED) {
            return state(DOOR_CALLBACK, SignalState.CLOSED, "SOURCE_CLOSED",
                    "The body source is closed.");
        }
        if (status.getState() == SourceStatus.State.PERMISSION_DENIED) {
            return state(DOOR_CALLBACK, SignalState.PERMISSION_DENIED,
                    "PERMISSION_DENIED", status.getDetail());
        }
        if (status.getState() == SourceStatus.State.ERROR) {
            return state(DOOR_CALLBACK, SignalState.ERROR,
                    status.getErrorCode(), status.getDetail());
        }
        if ("API_MISMATCH".equals(status.getErrorCode())) {
            return state(DOOR_CALLBACK, SignalState.ERROR,
                    "API_MISMATCH", status.getDetail());
        }
        if ("SERVICE_UNAVAILABLE".equals(status.getErrorCode())) {
            return state(DOOR_CALLBACK, SignalState.NOT_RECEIVED,
                    "SERVICE_UNAVAILABLE", status.getDetail());
        }
        return state(DOOR_CALLBACK, SignalState.NOT_RECEIVED, "SOURCE_NOT_STARTED",
                "Start the body source before probing the JS door callback.");
    }
}
