package org.jsapi.integration;

import android.content.Context;
import com.hkmc.telematics.hscan.tm_interface.TM_HSCANAdapter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;
import org.jsapi.hscan.HscanMilStatusObserver;
import org.jsapi.hscan.HscanReadClient;
import org.jsapi.hscan.HscanReadException;

/** HSCAN getters plus the existing MIL listener prototype behind the shared API. */
final class HscanVehicleDataSource extends BaseVehicleDataSource {
    static final String SPEED = "hscan.speed";
    static final String ODOMETER = "hscan.odometer";
    static final String FUEL_ECONOMY = "hscan.instant_fuel_economy";
    static final String FUEL_DISPLAY = "hscan.fuel_display_raw";
    static final String DISTANCE_EMPTY = "hscan.distance_empty_raw";
    static final String GEAR = "hscan.gear_position_raw";
    static final String ENGINE_TIME = "hscan.engine_running_time_raw";
    static final String LOW_FUEL_WARN = "hscan.low_fuel_warn_raw";
    static final String LOW_FUEL_MIL = "hscan.low_fuel_mil_raw";
    static final String ENGINE_MIL = "hscan.engine_mil_raw";
    private static final String ADAPTER_CLASS =
            "com.hkmc.telematics.hscan.tm_interface.TM_HSCANAdapter";

    private final Context context;
    private final HscanReadClient client = new HscanReadClient();
    private HscanMilStatusObserver milObserver;
    private boolean started;
    private boolean starting;
    private boolean closed;
    private boolean closing;
    private String milErrorCode;
    private SignalState milErrorState;

    HscanVehicleDataSource(Context context) {
        super("hscan-read", new String[] { SPEED, ODOMETER, FUEL_ECONOMY, FUEL_DISPLAY,
                DISTANCE_EMPTY, GEAR, ENGINE_TIME, LOW_FUEL_WARN, LOW_FUEL_MIL, ENGINE_MIL });
        this.context = context;
    }

    /** Starts listener setup without holding this source monitor across main-looper dispatch. */
    public void start() {
        synchronized (this) {
            if (started || closed || getStatus().getState() == SourceStatus.State.CLOSED) return;
            started = true;
            starting = true;
        }
        try {
            TM_HSCANAdapter adapter = getDefaultAdapter();
            if (adapter == null) {
                finishStart(SourceStatus.State.UNAVAILABLE, SignalState.NOT_RECEIVED,
                        "SERVICE_UNAVAILABLE", "HSCAN adapter is unavailable.");
                return;
            }
            HscanMilStatusObserver observer = client.observeMilStatusesRaw(adapter, context,
                    new HscanMilStatusObserver.Callback() {
                        public void onLowFuelStatusRaw(byte value) {
                            publish(SignalReading.available(LOW_FUEL_MIL, Byte.valueOf(value),
                                    Byte.valueOf(value), null, getSourceId(),
                                    System.currentTimeMillis()));
                        }
                    }, new HscanMilStatusObserver.EngineMilCallback() {
                        public void onEngineMilStatusRaw(byte value) {
                            publish(SignalReading.available(ENGINE_MIL, Byte.valueOf(value),
                                    Byte.valueOf(value), null, getSourceId(),
                                    System.currentTimeMillis()));
                        }
                    });
            synchronized (this) { milObserver = observer; }
            if (!isClosed()) observer.start();
            finishStart(SourceStatus.State.READY, null, null,
                    "HSCAN adapter and MIL listener registration returned.");
        } catch (HscanReadException e) {
            finishStart(sourceState(e), hscanState(e), code(e),
                    "HSCAN adapter or listener initialization failed.");
        } catch (RuntimeException e) {
            finishStart(IntegrationErrors.sourceState(e), IntegrationErrors.signalState(e),
                    IntegrationErrors.code(e), "HSCAN adapter initialization failed.");
        }
    }

    public SignalReading<?> readSignal(String signalId) {
        if (!supports(signalId)) return unsupported(signalId);
        try {
            Object value;
            String unit = null;
            if (SPEED.equals(signalId)) {
                value = Float.valueOf(client.readSpeed(context));
                unit = "km/h (app label; vehicle unit unverified)";
            } else if (ODOMETER.equals(signalId)) {
                value = Float.valueOf(client.readOdometer(context));
                unit = "km (app label; vehicle unit unverified)";
            } else if (FUEL_ECONOMY.equals(signalId)) {
                value = Float.valueOf(client.readInstantFuelEconomy(context,
                        HscanReadClient.FuelEconomyUnit.KM_PER_LITER));
                unit = "km/L (app label; vehicle unit unverified)";
            } else if (FUEL_DISPLAY.equals(signalId)) {
                value = Integer.valueOf(client.readFuelDisplayLevelRaw(context));
            } else if (DISTANCE_EMPTY.equals(signalId)) {
                value = Integer.valueOf(client.readDistanceEmptyRaw(context));
            } else if (GEAR.equals(signalId)) {
                value = Integer.valueOf(client.readGearPositionRaw(context));
            } else if (ENGINE_TIME.equals(signalId)) {
                value = Long.valueOf(client.readEngineRunningTimeRaw(context));
            } else if (LOW_FUEL_WARN.equals(signalId)) {
                value = Byte.valueOf(client.readLowFuelWarnRaw(context));
            } else if (LOW_FUEL_MIL.equals(signalId) || ENGINE_MIL.equals(signalId)) {
                synchronized (this) {
                    Byte last = milObserver == null ? null
                            : LOW_FUEL_MIL.equals(signalId)
                                    ? milObserver.getLastValueRaw()
                                    : milObserver.getLastEngineMilStatusRaw();
                    if (last == null) return state(signalId,
                            milErrorState == null ? SignalState.NOT_RECEIVED : milErrorState,
                            milErrorCode == null ? "NO_CALLBACK" : milErrorCode,
                            milErrorCode == null ? "MIL listener has not received a callback."
                                    : "MIL listener initialization failed.");
                    value = last;
                }
            } else {
                return unsupported(signalId);
            }
            markReady("HSCAN getter returned a value; value validity is not established.");
            return SignalReading.available(signalId, value, value, unit, getSourceId(),
                    System.currentTimeMillis());
        } catch (HscanReadException e) {
            return readingFailure(signalId, e);
        } catch (RuntimeException e) {
            return readingFailure(signalId, e);
        }
    }

    public void close() {
        HscanMilStatusObserver observer;
        synchronized (this) {
            if (getStatus().getState() == SourceStatus.State.CLOSED || closing) return;
            closed = true;
            if (starting) return;
            closing = true;
            observer = milObserver;
        }
        finishClose(observer);
    }

    private void finishStart(SourceStatus.State state, SignalState failureState,
            String errorCode, String detail) {
        HscanMilStatusObserver observer;
        boolean closeAfterStart;
        synchronized (this) {
            starting = false;
            observer = milObserver;
            closeAfterStart = closed;
            if (closeAfterStart) {
                if (!closing) closing = true;
            } else {
                milErrorCode = errorCode;
                milErrorState = failureState;
                if (state == SourceStatus.State.READY) markReady(detail);
                else setStatus(state, errorCode, detail);
            }
        }
        if (closeAfterStart) finishClose(observer);
    }

    private void finishClose(HscanMilStatusObserver observer) {
        try {
            if (observer != null) observer.close();
        } catch (HscanReadException e) {
            synchronized (this) {
                closing = false;
                setStatus(SourceStatus.State.ERROR, code(e), "MIL listener unregister failed.");
            }
            return;
        }
        synchronized (this) {
            closing = false;
            setStatus(SourceStatus.State.CLOSED, null, null);
        }
    }

    private synchronized boolean isClosed() { return closed; }

    private SignalReading<?> readingFailure(String signalId, Throwable failure) {
        SignalState state = failure instanceof HscanReadException
                ? hscanState((HscanReadException) failure) : IntegrationErrors.signalState(failure);
        String code = failure instanceof HscanReadException
                ? ((HscanReadException) failure).getReason().name()
                : IntegrationErrors.code(failure);
        setStatus(state == SignalState.PERMISSION_DENIED ? SourceStatus.State.PERMISSION_DENIED
                : SourceStatus.State.ERROR, code, "HSCAN getter call failed.");
        return state(signalId, state, code, "HSCAN getter call failed.");
    }

    private TM_HSCANAdapter getDefaultAdapter() throws HscanReadException {
        try {
            Class<?> type = Class.forName(ADAPTER_CLASS, true, context.getClassLoader());
            Method method = type.getMethod("getDefaultAdapter", Context.class);
            Object value = method.invoke(null, context);
            if (value == null) return null;
            if (!(value instanceof TM_HSCANAdapter)) {
                throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, null);
            }
            return (TM_HSCANAdapter) value;
        } catch (ClassNotFoundException e) {
            throw new HscanReadException(HscanReadException.Reason.LIBRARY_UNAVAILABLE, e);
        } catch (NoSuchMethodException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (IllegalAccessException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new HscanReadException(cause instanceof SecurityException
                    ? HscanReadException.Reason.CALL_FAILED : HscanReadException.Reason.CALL_FAILED,
                    cause);
        } catch (SecurityException e) {
            throw new HscanReadException(HscanReadException.Reason.CALL_FAILED, e);
        } catch (LinkageError e) {
            throw new HscanReadException(HscanReadException.Reason.LIBRARY_UNAVAILABLE, e);
        }
    }

    private static SignalState hscanState(HscanReadException failure) {
        Throwable cause = failure.getCause();
        return cause instanceof SecurityException ? SignalState.PERMISSION_DENIED
                : failure.getReason() == HscanReadException.Reason.LIBRARY_UNAVAILABLE
                        || failure.getReason() == HscanReadException.Reason.SERVICE_UNAVAILABLE
                        ? SignalState.NOT_RECEIVED : SignalState.ERROR;
    }

    private static SourceStatus.State sourceState(HscanReadException failure) {
        return hscanState(failure) == SignalState.PERMISSION_DENIED
                ? SourceStatus.State.PERMISSION_DENIED
                : failure.getReason() == HscanReadException.Reason.LIBRARY_UNAVAILABLE
                        || failure.getReason() == HscanReadException.Reason.SERVICE_UNAVAILABLE
                        ? SourceStatus.State.UNAVAILABLE : SourceStatus.State.ERROR;
    }

    private static String code(HscanReadException failure) {
        return failure.getCause() instanceof SecurityException ? "PERMISSION_DENIED"
                : failure.getReason().name();
    }
}
