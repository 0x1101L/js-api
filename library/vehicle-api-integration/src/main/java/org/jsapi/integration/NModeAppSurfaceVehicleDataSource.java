package org.jsapi.integration;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;

/** Probes a historical N-mode service candidate without assuming an HMD5 Binder contract. */
final class NModeAppSurfaceVehicleDataSource extends BaseVehicleDataSource {
    static final String POWER = VehicleSignalIds.NMODE_POWER;
    static final String TORQUE = VehicleSignalIds.NMODE_TORQUE;
    static final String TURBO = VehicleSignalIds.NMODE_TURBO;
    static final String G_FORCE = VehicleSignalIds.NMODE_G_FORCE;
    static final String OIL_COOLANT_TEMPERATURE =
            VehicleSignalIds.NMODE_OIL_COOLANT_TEMPERATURE;

    // Historical candidate; HMD5 image membership and external access are unverified.
    static final String SERVICE_PACKAGE = "com.hkmc.app.nmode.ui";
    static final String SERVICE_CLASS =
            "com.hkmc.app.nmode.service.CANInformationAppService";

    private final Context context;
    private final ServiceConnection connection;
    private boolean started;
    private boolean closed;
    private boolean binding;
    private boolean bound;
    private boolean connected;
    private boolean unbinding;
    private boolean releaseWhenBound;
    private boolean closeWhenUnbound;

    NModeAppSurfaceVehicleDataSource(Context context) {
        super("nmode-app-surface", new String[] {
                POWER, TORQUE, TURBO, G_FORCE, OIL_COOLANT_TEMPERATURE
        });
        if (context == null) throw new IllegalArgumentException("context is required");
        Context application = context.getApplicationContext();
        this.context = application == null ? context : application;
        this.connection = new ServiceConnection() {
            public void onServiceConnected(ComponentName name, IBinder binder) {
                connected(name, binder);
            }

            public void onServiceDisconnected(ComponentName name) {
                disconnected(name);
            }
        };
    }

    public void start() {
        synchronized (this) {
            if (started || closed) return;
            started = true;
            binding = true;
            setStatus(SourceStatus.State.INITIALIZING, "BINDING_NMODE_SERVICE",
                    "Binding to a historical N-mode service candidate; HMD5 image presence, permission, and external contract are unverified.");
        }

        boolean accepted;
        try {
            Intent intent = new Intent().setClassName(SERVICE_PACKAGE, SERVICE_CLASS);
            accepted = context.bindService(intent, connection, Context.BIND_AUTO_CREATE);
        } catch (SecurityException e) {
            bindingFailed(SourceStatus.State.PERMISSION_DENIED, "PERMISSION_DENIED",
                    "The JS N-mode service denied the explicit binding.");
            return;
        } catch (RuntimeException e) {
            bindingFailed(IntegrationErrors.sourceState(e), IntegrationErrors.code(e),
                    "The JS N-mode service binding failed.");
            return;
        } catch (LinkageError e) {
            bindingFailed(SourceStatus.State.ERROR, "API_MISMATCH",
                    "Android Binder APIs required for the JS N-mode service are unavailable.");
            return;
        }

        boolean shouldUnbind;
        synchronized (this) {
            binding = false;
            if (!accepted) {
                if (!closed && !connected) {
                    setStatus(SourceStatus.State.UNAVAILABLE, "SERVICE_UNAVAILABLE",
                            "Android did not accept the explicit JS N-mode service binding.");
                }
                return;
            }
            bound = true;
            shouldUnbind = closed || releaseWhenBound;
            if (shouldUnbind) {
                bound = false;
                unbinding = true;
            } else if (!connected) {
                setStatus(SourceStatus.State.INITIALIZING, "BIND_PENDING",
                        "The JS N-mode service connection callback is pending.");
            }
        }
        if (shouldUnbind) unbindConnection();
    }

    public SignalReading<?> readSignal(String signalId) {
        if (!supports(signalId)) return unsupported(signalId);
        SourceStatus status = getStatus();
        if (status.getState() == SourceStatus.State.CLOSED) {
            return state(signalId, SignalState.CLOSED, "SOURCE_CLOSED",
                    "The N-mode app-surface source is closed.");
        }
        if (status.getState() == SourceStatus.State.PERMISSION_DENIED) {
            return state(signalId, SignalState.PERMISSION_DENIED, "PERMISSION_DENIED",
                    "The JS N-mode service denied the explicit binding.");
        }
        if (status.getState() == SourceStatus.State.ERROR) {
            return state(signalId, SignalState.ERROR, status.getErrorCode(), status.getDetail());
        }
        if (status.getState() == SourceStatus.State.UNAVAILABLE) {
            return state(signalId, SignalState.NOT_RECEIVED, status.getErrorCode(),
                    status.getDetail());
        }
        return state(signalId, SignalState.NOT_RECEIVED,
                status.getErrorCode() == null ? "BIND_NOT_ATTEMPTED" : status.getErrorCode(),
                status.getDetail() == null
                        ? "No HMD5 external read contract for these values is verified."
                        : status.getDetail());
    }

    public void close() {
        boolean shouldUnbind;
        synchronized (this) {
            if (closed) return;
            closeWhenUnbound = true;
            if (unbinding) return;
            if (binding) {
                closed = true;
                setStatus(SourceStatus.State.CLOSED, null, null);
                return;
            }
            shouldUnbind = bound;
            if (shouldUnbind) {
                bound = false;
                unbinding = true;
            } else {
                closed = true;
                setStatus(SourceStatus.State.CLOSED, null, null);
                return;
            }
        }
        if (shouldUnbind) unbindConnection();
    }

    private void connected(ComponentName name, IBinder binder) {
        boolean shouldUnbind;
        synchronized (this) {
            if (closed) {
                releaseWhenBound = true;
                return;
            }
            connected = true;
            if (!isExpectedComponent(name)) {
                setStatus(SourceStatus.State.ERROR, "API_MISMATCH",
                        "The explicit N-mode binding resolved to an unexpected component.");
            } else if (binder == null) {
                setStatus(SourceStatus.State.UNAVAILABLE, "SERVICE_UNAVAILABLE",
                        "The JS N-mode service connected without a Binder.");
            } else {
                setStatus(SourceStatus.State.ERROR, "API_MISMATCH",
                        "The candidate service returned a Binder, but its HMD5 external read contract is unverified.");
            }
            releaseWhenBound = true;
            shouldUnbind = bound && !unbinding;
            if (shouldUnbind) {
                bound = false;
                unbinding = true;
            }
        }
        if (shouldUnbind) unbindConnection();
    }

    private void disconnected(ComponentName name) {
        synchronized (this) {
            if (closed) return;
            connected = false;
            setStatus(SourceStatus.State.UNAVAILABLE, "SERVICE_UNAVAILABLE",
                    isExpectedComponent(name)
                            ? "The JS N-mode service disconnected before exposing an external read surface."
                            : "The N-mode service connection changed to an unexpected component.");
        }
    }

    private synchronized void bindingFailed(SourceStatus.State state, String code,
            String detail) {
        binding = false;
        if (closed) return;
        setStatus(state, code, detail);
    }

    private void unbindConnection() {
        try {
            context.unbindService(connection);
        } catch (SecurityException e) {
            unbindFailed("PERMISSION_DENIED",
                    "The JS N-mode service binding could not be released.");
            return;
        } catch (RuntimeException e) {
            unbindFailed("UNBIND_FAILED", "The JS N-mode service binding could not be released.");
            return;
        }

        synchronized (this) {
            bound = false;
            unbinding = false;
            if (closeWhenUnbound) {
                closed = true;
                setStatus(SourceStatus.State.CLOSED, null, null);
            }
        }
    }

    private synchronized void unbindFailed(String code, String detail) {
        bound = true;
        unbinding = false;
        closed = false;
        setStatus(SourceStatus.State.ERROR, code, detail);
    }

    private static boolean isExpectedComponent(ComponentName name) {
        return name != null && SERVICE_PACKAGE.equals(name.getPackageName())
                && SERVICE_CLASS.equals(name.getClassName());
    }
}
