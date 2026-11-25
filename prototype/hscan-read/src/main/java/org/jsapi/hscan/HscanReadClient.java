package org.jsapi.hscan;

import android.content.Context;
import com.hkmc.telematics.hscan.tm_interface.RSSListener.HSRSSSignalStatus;
import com.hkmc.telematics.hscan.tm_interface.TM_HSCANAdapter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Read-only adapter for the JS head unit's OEM HSCAN shared library. */
public final class HscanReadClient {
    private static final String ADAPTER_CLASS =
            "com.hkmc.telematics.hscan.tm_interface.TM_HSCANAdapter";
    private static final byte SPEED_KMH = 0;
    private static final byte ODOMETER_KM = 1;

    /** Unit labels and codes observed in the JS app wrapper; vehicle values remain unverified. */
    public enum FuelEconomyUnit {
        KM_PER_LITER((byte) 0),
        US_MPG((byte) 1),
        UK_MPG((byte) 2),
        LITERS_PER_100_KM((byte) 3);

        private final byte apiValue;
        FuelEconomyUnit(byte apiValue) { this.apiValue = apiValue; }
    }

    public Snapshot read(Context context) throws HscanReadException {
        if (context == null) {
            throw new HscanReadException(HscanReadException.Reason.INVALID_CONTEXT, null);
        }

        final Class<?> adapterClass;
        try {
            adapterClass = Class.forName(ADAPTER_CLASS, true, context.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new HscanReadException(HscanReadException.Reason.LIBRARY_UNAVAILABLE, e);
        } catch (SecurityException e) {
            throw new HscanReadException(HscanReadException.Reason.LIBRARY_UNAVAILABLE, e);
        } catch (LinkageError e) {
            throw new HscanReadException(HscanReadException.Reason.LIBRARY_UNAVAILABLE, e);
        }

        try {
            Method getDefaultAdapter = adapterClass.getMethod("getDefaultAdapter", Context.class);
            Object adapter = getDefaultAdapter.invoke(null, context);
            if (adapter == null) {
                throw new HscanReadException(HscanReadException.Reason.SERVICE_UNAVAILABLE, null);
            }

            Method getCarSpeed = adapterClass.getMethod("getCarSpeed", Byte.TYPE);
            Method getOdometer = adapterClass.getMethod("getOdometer", Byte.TYPE);
            float speedKmh = numericValue(getCarSpeed.invoke(adapter, Byte.valueOf(SPEED_KMH)));
            float odometerKm = numericValue(getOdometer.invoke(adapter, Byte.valueOf(ODOMETER_KM)));
            return new Snapshot(speedKmh, odometerKm, System.currentTimeMillis());
        } catch (NoSuchMethodException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (IllegalAccessException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (IllegalArgumentException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new HscanReadException(HscanReadException.Reason.CALL_FAILED, cause);
        } catch (SecurityException e) {
            throw new HscanReadException(HscanReadException.Reason.CALL_FAILED, e);
        }
    }

    /** Read one value independently, so an odometer failure cannot hide a speed result. */
    public float readSpeed(Context context) throws HscanReadException {
        return readOne(context, "getCarSpeed", SPEED_KMH);
    }

    /** Read one value independently, so a speed failure cannot hide an odometer result. */
    public float readOdometer(Context context) throws HscanReadException {
        return readOne(context, "getOdometer", ODOMETER_KM);
    }

    /** Read the OEM instantaneous-fuel-economy getter in the requested JS-app unit. */
    public float readInstantFuelEconomy(Context context, FuelEconomyUnit unit)
            throws HscanReadException {
        if (unit == null) throw new IllegalArgumentException("unit is required");
        return readOne(context, "getCurrentFuelEconomy", unit.apiValue);
    }

    /** Return the OEM display-level code unchanged; its vehicle meaning is unverified. */
    public int readFuelDisplayLevelRaw(Context context) throws HscanReadException {
        return readIntRaw(context, "getFuelDispLvl");
    }

    /** Return the OEM distance-to-empty value unchanged; its unit and meaning are unverified. */
    public int readDistanceEmptyRaw(Context context) throws HscanReadException {
        return readIntRaw(context, "getDistanceEmptyInfo");
    }

    /** Return the OEM gear-position code unchanged; its vehicle meaning is unverified. */
    public int readGearPositionRaw(Context context) throws HscanReadException {
        return readIntRaw(context, "getGearPosition");
    }

    /** Return the OEM engine-running-time value unchanged; its unit is unverified. */
    public long readEngineRunningTimeRaw(Context context) throws HscanReadException {
        return ((Long) readPrimitiveRaw(context, "getEngineRunningTime", Long.TYPE)).longValue();
    }

    /** Return the OEM low-fuel-warning code unchanged; its meaning is unverified. */
    public byte readLowFuelWarnRaw(Context context) throws HscanReadException {
        return ((Byte) readPrimitiveRaw(context, "getLowFuelWarn", Byte.TYPE)).byteValue();
    }

    /** Extract the JS RSS callback object's getAbs() boolean without changing its value. */
    public boolean readRssAbsRaw(HSRSSSignalStatus signalStatus) throws HscanReadException {
        if (signalStatus == null) throw new IllegalArgumentException("signalStatus is required");
        try {
            Method getter = signalStatus.getClass().getMethod("getAbs");
            if (getter.getReturnType() != Boolean.TYPE) {
                throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, null);
            }
            return ((Boolean) getter.invoke(signalStatus)).booleanValue();
        } catch (NoSuchMethodException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (IllegalAccessException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (IllegalArgumentException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (InvocationTargetException e) {
            throw new HscanReadException(HscanReadException.Reason.CALL_FAILED,
                    e.getCause() == null ? e : e.getCause());
        } catch (SecurityException e) {
            throw new HscanReadException(HscanReadException.Reason.CALL_FAILED, e);
        }
    }

    /** Extract the JS RSS callback object's getTcs() boolean without changing its value. */
    public boolean readRssTcsRaw(HSRSSSignalStatus signalStatus) throws HscanReadException {
        if (signalStatus == null) throw new IllegalArgumentException("signalStatus is required");
        try {
            Method getter = signalStatus.getClass().getMethod("getTcs");
            if (getter.getReturnType() != Boolean.TYPE) {
                throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, null);
            }
            return ((Boolean) getter.invoke(signalStatus)).booleanValue();
        } catch (NoSuchMethodException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (IllegalAccessException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (IllegalArgumentException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (InvocationTargetException e) {
            throw new HscanReadException(HscanReadException.Reason.CALL_FAILED,
                    e.getCause() == null ? e : e.getCause());
        } catch (SecurityException e) {
            throw new HscanReadException(HscanReadException.Reason.CALL_FAILED, e);
        }
    }

    /** Extract the JS RSS callback object's getEsp() boolean without changing its value. */
    public boolean readRssEspRaw(HSRSSSignalStatus signalStatus) throws HscanReadException {
        if (signalStatus == null) throw new IllegalArgumentException("signalStatus is required");
        try {
            Method getter = signalStatus.getClass().getMethod("getEsp");
            if (getter.getReturnType() != Boolean.TYPE) {
                throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, null);
            }
            return ((Boolean) getter.invoke(signalStatus)).booleanValue();
        } catch (NoSuchMethodException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (IllegalAccessException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (IllegalArgumentException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (InvocationTargetException e) {
            throw new HscanReadException(HscanReadException.Reason.CALL_FAILED,
                    e.getCause() == null ? e : e.getCause());
        } catch (SecurityException e) {
            throw new HscanReadException(HscanReadException.Reason.CALL_FAILED, e);
        }
    }

    /** Create an observer for an OEM adapter obtained by the consuming application. */
    public HscanMilStatusObserver observeLowFuelStatusRaw(
            TM_HSCANAdapter adapter, Context context,
            HscanMilStatusObserver.Callback callback) {
        return new HscanMilStatusObserver(adapter, context, callback);
    }

    /** Observe both byte values consumed from the JS MIL callback. */
    public HscanMilStatusObserver observeMilStatusesRaw(TM_HSCANAdapter adapter,
            Context context, HscanMilStatusObserver.Callback lowFuelCallback,
            HscanMilStatusObserver.EngineMilCallback engineMilCallback) {
        if (lowFuelCallback == null) throw new IllegalArgumentException("lowFuelCallback is required");
        if (engineMilCallback == null) {
            throw new IllegalArgumentException("engineMilCallback is required");
        }
        return new HscanMilStatusObserver(adapter, context, lowFuelCallback, engineMilCallback);
    }

    private int readIntRaw(Context context, String method) throws HscanReadException {
        return ((Integer) readPrimitiveRaw(context, method, Integer.TYPE)).intValue();
    }

    private Object readPrimitiveRaw(Context context, String method, Class<?> returnType)
            throws HscanReadException {
        if (context == null) throw new HscanReadException(HscanReadException.Reason.INVALID_CONTEXT, null);
        final Class<?> adapterClass;
        try {
            adapterClass = Class.forName(ADAPTER_CLASS, true, context.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new HscanReadException(HscanReadException.Reason.LIBRARY_UNAVAILABLE, e);
        } catch (SecurityException e) {
            throw new HscanReadException(HscanReadException.Reason.LIBRARY_UNAVAILABLE, e);
        } catch (LinkageError e) {
            throw new HscanReadException(HscanReadException.Reason.LIBRARY_UNAVAILABLE, e);
        }
        try {
            Object adapter = adapterClass.getMethod("getDefaultAdapter", Context.class).invoke(null, context);
            if (adapter == null) throw new HscanReadException(HscanReadException.Reason.SERVICE_UNAVAILABLE, null);
            Method getter = adapterClass.getMethod(method);
            if (getter.getReturnType() != returnType) {
                throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, null);
            }
            return getter.invoke(adapter);
        } catch (NoSuchMethodException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (IllegalAccessException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (IllegalArgumentException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (InvocationTargetException e) {
            throw new HscanReadException(HscanReadException.Reason.CALL_FAILED, e.getCause() == null ? e : e.getCause());
        } catch (SecurityException e) {
            throw new HscanReadException(HscanReadException.Reason.CALL_FAILED, e);
        }
    }

    private float readOne(Context context, String method, byte unit) throws HscanReadException {
        if (context == null) throw new HscanReadException(HscanReadException.Reason.INVALID_CONTEXT, null);
        final Class<?> adapterClass;
        try {
            adapterClass = Class.forName(ADAPTER_CLASS, true, context.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new HscanReadException(HscanReadException.Reason.LIBRARY_UNAVAILABLE, e);
        } catch (SecurityException e) {
            throw new HscanReadException(HscanReadException.Reason.LIBRARY_UNAVAILABLE, e);
        } catch (LinkageError e) {
            throw new HscanReadException(HscanReadException.Reason.LIBRARY_UNAVAILABLE, e);
        }
        try {
            Object adapter = adapterClass.getMethod("getDefaultAdapter", Context.class).invoke(null, context);
            if (adapter == null) throw new HscanReadException(HscanReadException.Reason.SERVICE_UNAVAILABLE, null);
            Object result = adapterClass.getMethod(method, Byte.TYPE).invoke(adapter, Byte.valueOf(unit));
            return numericValue(result);
        } catch (NoSuchMethodException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (IllegalAccessException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (IllegalArgumentException e) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, e);
        } catch (InvocationTargetException e) {
            throw new HscanReadException(HscanReadException.Reason.CALL_FAILED, e.getCause() == null ? e : e.getCause());
        } catch (SecurityException e) {
            throw new HscanReadException(HscanReadException.Reason.CALL_FAILED, e);
        }
    }

    private static float numericValue(Object result) throws HscanReadException {
        if (!(result instanceof Number)) {
            throw new HscanReadException(HscanReadException.Reason.API_MISMATCH, null);
        }
        return ((Number) result).floatValue();
    }

    public static final class Snapshot {
        public final float speedKmh;
        public final float odometerKm;
        public final long sampledAtMillis;

        private Snapshot(float speedKmh, float odometerKm, long sampledAtMillis) {
            this.speedKmh = speedKmh;
            this.odometerKm = odometerKm;
            this.sampledAtMillis = sampledAtMillis;
        }
    }
}
