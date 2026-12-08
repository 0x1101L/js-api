package org.jsapi.hscan;
import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import com.hkmc.telematics.hscan.tm_interface.milListener.HSMILListener;
import com.hkmc.telematics.hscan.tm_interface.RSSListener.HSRSSSignalStatus;
import com.hkmc.telematics.hscan.tm_interface.TM_HSCANAdapter;
import com.hkmc.telematics.hscan.tm_interface.milListener.HSMILStatus;
public final class HscanReadClientTest {
    private static void check(boolean condition) { if (!condition) throw new AssertionError(); }
    // Load the existing fake separately with its gear getter renamed to model an older OEM API.
    private static ClassLoader adapterWithoutGearGetter() throws Exception {
        final String adapterName = "com.hkmc.telematics.hscan.tm_interface.TM_HSCANAdapter";
        InputStream input = TM_HSCANAdapter.class.getResourceAsStream("TM_HSCANAdapter.class");
        if (input == null) throw new AssertionError("fake adapter class missing");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            byte[] buffer = new byte[1024];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        } finally { input.close(); }
        final byte[] bytes = output.toByteArray();
        byte[] original = "getGearPosition".getBytes("UTF-8");
        byte[] replacement = "getGearPositioX".getBytes("UTF-8");
        int matches = 0;
        for (int i = 0; i <= bytes.length - original.length; i++) {
            boolean same = true;
            for (int j = 0; j < original.length; j++) {
                if (bytes[i + j] != original[j]) { same = false; break; }
            }
            if (same) {
                System.arraycopy(replacement, 0, bytes, i, replacement.length);
                matches++;
            }
        }
        if (matches != 1) throw new AssertionError("expected one fake getter name: " + matches);
        return new ClassLoader(TM_HSCANAdapter.class.getClassLoader()) {
            protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (!adapterName.equals(name)) return super.loadClass(name, resolve);
                Class<?> result = findLoadedClass(name);
                if (result == null) result = defineClass(name, bytes, 0, bytes.length);
                if (resolve) resolveClass(result);
                return result;
            }
        };
    }
    public static void main(String[] args) throws Exception {
        HscanReadClient client = new HscanReadClient(); Context context = new Context();
        final byte[] observedFuel = new byte[] { 0 };
        final byte[] observedEngineMil = new byte[] { 0 };
        HSMILListener.constructed = false;
        HSMILListener.lastConstructedOnMainLooper = false;
        HscanMilStatusObserver observer = client.observeMilStatusesRaw(
                new TM_HSCANAdapter(), context, new HscanMilStatusObserver.Callback() {
                    public void onLowFuelStatusRaw(byte value) { observedFuel[0] = value; }
                }, new HscanMilStatusObserver.EngineMilCallback() {
                    public void onEngineMilStatusRaw(byte value) { observedEngineMil[0] = value; }
                });
        check(!HSMILListener.constructed);
        check(observer.getLastValueRaw() == null && observer.getLastEngineMilStatusRaw() == null);
        observer.start();
        check(TM_HSCANAdapter.addMilCalls == 1 && observer.getLastValueRaw() == null
                && HSMILListener.lastConstructedOnMainLooper && !TM_HSCANAdapter.addMilOnMainLooper);
        byte[] callbackValues = { Byte.MIN_VALUE, -1, 0, 1, Byte.MAX_VALUE };
        for (byte value : callbackValues) {
            byte engineMilValue = (byte) -value;
            TM_HSCANAdapter.milListener.onNotiMILStatus(new HSMILStatus(value, engineMilValue));
            check(observedFuel[0] == value && observer.getLastValueRaw().byteValue() == value);
            check(observedEngineMil[0] == engineMilValue
                    && observer.getLastEngineMilStatusRaw().byteValue() == engineMilValue);
        }
        observer.close();
        check(TM_HSCANAdapter.removeMilCalls == 1 && TM_HSCANAdapter.milListener == null
                && !TM_HSCANAdapter.removeMilOnMainLooper);
        try { observer.start(); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.CLIENT_CLOSED); }
        try {
            client.observeLowFuelStatusRaw(new TM_HSCANAdapter(), context, null);
            throw new AssertionError("null low-fuel callback accepted");
        } catch (IllegalArgumentException expected) { }
        try {
            client.observeMilStatusesRaw(new TM_HSCANAdapter(), context,
                    new HscanMilStatusObserver.Callback() {
                        public void onLowFuelStatusRaw(byte value) { }
                    }, null);
            throw new AssertionError("null engine callback accepted");
        } catch (IllegalArgumentException expected) { }
        final byte[] legacyLowFuelValue = new byte[] { 0 };
        HscanMilStatusObserver legacyObserver = client.observeLowFuelStatusRaw(
                new TM_HSCANAdapter(), context, new HscanMilStatusObserver.Callback() {
                    public void onLowFuelStatusRaw(byte value) { legacyLowFuelValue[0] = value; }
                });
        legacyObserver.start();
        TM_HSCANAdapter.milListener.onNotiMILStatus(new HSMILStatus((byte) -11, (byte) 77) {
            @Override public byte getEMSMILStatus() {
                throw new UnsupportedOperationException("not required by single-signal observer");
            }
        });
        check(legacyLowFuelValue[0] == (byte) -11
                && legacyObserver.getLastValueRaw().byteValue() == (byte) -11
                && legacyObserver.getLastEngineMilStatusRaw() == null);
        legacyObserver.close();

        HscanMilStatusObserver nullStatusObserver = client.observeLowFuelStatusRaw(
                new TM_HSCANAdapter(), context, new HscanMilStatusObserver.Callback() {
                    public void onLowFuelStatusRaw(byte value) { }
                });
        nullStatusObserver.start();
        TM_HSCANAdapter.milListener.onNotiMILStatus(null);
        check(nullStatusObserver.getLastValueRaw() == null);
        nullStatusObserver.close();

        final int[] survivingCallbackCount = new int[] { 0 };
        HscanMilStatusObserver isolatedCallbacks = client.observeMilStatusesRaw(
                new TM_HSCANAdapter(), context, new HscanMilStatusObserver.Callback() {
                    public void onLowFuelStatusRaw(byte value) {
                        throw new IllegalStateException("low-fuel consumer failure");
                    }
                }, new HscanMilStatusObserver.EngineMilCallback() {
                    public void onEngineMilStatusRaw(byte value) { survivingCallbackCount[0]++; }
                });
        isolatedCallbacks.start();
        try {
            TM_HSCANAdapter.milListener.onNotiMILStatus(new HSMILStatus((byte) -7, (byte) 9));
            throw new AssertionError("callback failure was swallowed");
        } catch (IllegalStateException expected) { }
        check(survivingCallbackCount[0] == 1
                && isolatedCallbacks.getLastValueRaw().byteValue() == (byte) -7
                && isolatedCallbacks.getLastEngineMilStatusRaw().byteValue() == (byte) 9);
        isolatedCallbacks.close();

        final int[] survivingLowFuelCallbackCount = new int[] { 0 };
        HscanMilStatusObserver isolatedEngineCallback = client.observeMilStatusesRaw(
                new TM_HSCANAdapter(), context, new HscanMilStatusObserver.Callback() {
                    public void onLowFuelStatusRaw(byte value) {
                        survivingLowFuelCallbackCount[0]++;
                    }
                }, new HscanMilStatusObserver.EngineMilCallback() {
                    public void onEngineMilStatusRaw(byte value) {
                        throw new IllegalStateException("engine MIL consumer failure");
                    }
                });
        isolatedEngineCallback.start();
        try {
            TM_HSCANAdapter.milListener.onNotiMILStatus(new HSMILStatus((byte) 4, (byte) -8));
            throw new AssertionError("callback failure was swallowed");
        } catch (IllegalStateException expected) { }
        check(survivingLowFuelCallbackCount[0] == 1
                && isolatedEngineCallback.getLastValueRaw().byteValue() == (byte) 4
                && isolatedEngineCallback.getLastEngineMilStatusRaw().byteValue() == (byte) -8);
        isolatedEngineCallback.close();

        TM_HSCANAdapter.failMilAdd = true;
        HscanMilStatusObserver failedRegistration = client.observeLowFuelStatusRaw(
                new TM_HSCANAdapter(), context, new HscanMilStatusObserver.Callback() {
                    public void onLowFuelStatusRaw(byte value) { }
                });
        try { failedRegistration.start(); throw new AssertionError(); }
        catch (HscanReadException e) {
            check(e.getReason() == HscanReadException.Reason.CALL_FAILED
                    && e.getCause() instanceof IllegalStateException);
        }
        TM_HSCANAdapter.failMilAdd = false;
        check(TM_HSCANAdapter.milListener == null);

        HscanMilStatusObserver retryRemoval = client.observeLowFuelStatusRaw(
                new TM_HSCANAdapter(), context, new HscanMilStatusObserver.Callback() {
                    public void onLowFuelStatusRaw(byte value) { }
                });
        retryRemoval.start();
        TM_HSCANAdapter.failMilRemove = true;
        try { retryRemoval.close(); throw new AssertionError(); }
        catch (HscanReadException e) {
            check(e.getReason() == HscanReadException.Reason.CALL_FAILED);
        }
        TM_HSCANAdapter.failMilRemove = false;
        retryRemoval.close();
        check(TM_HSCANAdapter.milListener == null);
        Context missing = new Context() {
            public ClassLoader getClassLoader() { return new ClassLoader(null) {}; }
        };
        try { client.readSpeed(missing); throw new AssertionError(); } catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.LIBRARY_UNAVAILABLE); }
        Context brokenLibrary = new Context() {
            public ClassLoader getClassLoader() {
                return new ClassLoader(null) {
                    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                        if (name.startsWith("com.hkmc.telematics.hscan")) {
                            throw new NoClassDefFoundError("missing OEM dependency");
                        }
                        return super.loadClass(name, resolve);
                    }
                };
            }
        };
        try { client.readSpeed(brokenLibrary); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.LIBRARY_UNAVAILABLE && e.getCause() instanceof LinkageError); }
        final ClassLoader olderAdapter = adapterWithoutGearGetter();
        Context olderContext = new Context() {
            public ClassLoader getClassLoader() { return olderAdapter; }
        };
        // The adapter and a different getter are available; only the requested method is absent.
        Class<?> olderClass = olderAdapter.loadClass("com.hkmc.telematics.hscan.tm_interface.TM_HSCANAdapter");
        check(olderClass.getMethod("getFuelDispLvl") != null);
        try { client.readGearPositionRaw(olderContext); throw new AssertionError(); }
        catch (HscanReadException e) {
            check(e.getReason() == HscanReadException.Reason.API_MISMATCH && e.getCause() instanceof NoSuchMethodException);
        }
        check(client.readRssAbsRaw(new HSRSSSignalStatus(true)));
        check(!client.readRssAbsRaw(new HSRSSSignalStatus(false)));
        check(client.readRssTcsRaw(new HSRSSSignalStatus(false, true)));
        check(!client.readRssTcsRaw(new HSRSSSignalStatus(true, false)));
        check(client.readRssEspRaw(new HSRSSSignalStatus(false, false, true)));
        check(!client.readRssEspRaw(new HSRSSSignalStatus(true, true, false)));
        HSRSSSignalStatus.failAbs = true;
        try { client.readRssAbsRaw(new HSRSSSignalStatus(false)); throw new AssertionError(); }
        catch (HscanReadException e) {
            check(e.getReason() == HscanReadException.Reason.CALL_FAILED
                    && e.getCause() instanceof IllegalStateException);
        }
        HSRSSSignalStatus.failAbs = false;
        HSRSSSignalStatus.failTcs = true;
        try { client.readRssTcsRaw(new HSRSSSignalStatus(false, true)); throw new AssertionError(); }
        catch (HscanReadException e) {
            check(e.getReason() == HscanReadException.Reason.CALL_FAILED
                    && e.getCause() instanceof IllegalStateException);
        }
        HSRSSSignalStatus.failTcs = false;
        HSRSSSignalStatus.failEsp = true;
        try { client.readRssEspRaw(new HSRSSSignalStatus(false, false, true)); throw new AssertionError(); }
        catch (HscanReadException e) {
            check(e.getReason() == HscanReadException.Reason.CALL_FAILED
                    && e.getCause() instanceof IllegalStateException);
        }
        HSRSSSignalStatus.failEsp = false;
        try { client.readRssAbsRaw((HSRSSSignalStatus) null); throw new AssertionError(); }
        catch (IllegalArgumentException expected) { }
        try { client.readRssTcsRaw((HSRSSSignalStatus) null); throw new AssertionError(); }
        catch (IllegalArgumentException expected) { }
        try { client.readRssEspRaw((HSRSSSignalStatus) null); throw new AssertionError(); }
        catch (IllegalArgumentException expected) { }
        byte[] warningCodes = { Byte.MIN_VALUE, -1, 0, 1, Byte.MAX_VALUE };
        for (byte code : warningCodes) {
            TM_HSCANAdapter.lowFuelWarnResult = code;
            check(client.readLowFuelWarnRaw(context) == code);
        }
        TM_HSCANAdapter.failLowFuelWarn = true;
        try { client.readLowFuelWarnRaw(context); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.CALL_FAILED && e.getCause() instanceof IllegalStateException); }
        TM_HSCANAdapter.failLowFuelWarn = false;
        try { client.readLowFuelWarnRaw(null); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.INVALID_CONTEXT); }
        try { client.readLowFuelWarnRaw(missing); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.LIBRARY_UNAVAILABLE); }
        TM_HSCANAdapter.unavailable = true;
        try { client.readLowFuelWarnRaw(context); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.SERVICE_UNAVAILABLE); }
        TM_HSCANAdapter.unavailable = false;
        long[] engineTimes = { Long.MIN_VALUE, -1L, 0L, 4294967297L, Long.MAX_VALUE };
        for (long value : engineTimes) {
            TM_HSCANAdapter.engineRunningTimeResult = value;
            check(client.readEngineRunningTimeRaw(context) == value);
        }
        TM_HSCANAdapter.failEngineRunningTime = true;
        try { client.readEngineRunningTimeRaw(context); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.CALL_FAILED && e.getCause() instanceof IllegalStateException); }
        TM_HSCANAdapter.failEngineRunningTime = false;
        try { client.readEngineRunningTimeRaw(null); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.INVALID_CONTEXT); }
        try { client.readEngineRunningTimeRaw(missing); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.LIBRARY_UNAVAILABLE); }
        TM_HSCANAdapter.unavailable = true;
        try { client.readEngineRunningTimeRaw(context); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.SERVICE_UNAVAILABLE); }
        TM_HSCANAdapter.unavailable = false;
        int[] gearCodes = { Integer.MIN_VALUE, -1, 0, 1, 127, Integer.MAX_VALUE };
        for (int code : gearCodes) {
            TM_HSCANAdapter.gearPositionResult = code;
            check(client.readGearPositionRaw(context) == code);
        }
        TM_HSCANAdapter.failGearPosition = true;
        try { client.readGearPositionRaw(context); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.CALL_FAILED && e.getCause() instanceof IllegalStateException); }
        TM_HSCANAdapter.failGearPosition = false;
        try { client.readGearPositionRaw(null); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.INVALID_CONTEXT); }
        try { client.readGearPositionRaw(missing); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.LIBRARY_UNAVAILABLE); }
        TM_HSCANAdapter.unavailable = true;
        try { client.readGearPositionRaw(context); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.SERVICE_UNAVAILABLE); }
        TM_HSCANAdapter.unavailable = false;
        int[] distanceValues = { Integer.MIN_VALUE, -1, 0, 127, Integer.MAX_VALUE };
        for (int value : distanceValues) {
            TM_HSCANAdapter.distanceEmptyResult = value;
            check(client.readDistanceEmptyRaw(context) == value);
        }
        TM_HSCANAdapter.failDistanceEmpty = true;
        try { client.readDistanceEmptyRaw(context); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.CALL_FAILED && e.getCause() instanceof IllegalStateException); }
        TM_HSCANAdapter.failDistanceEmpty = false;
        try { client.readDistanceEmptyRaw(null); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.INVALID_CONTEXT); }
        try { client.readDistanceEmptyRaw(missing); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.LIBRARY_UNAVAILABLE); }
        TM_HSCANAdapter.unavailable = true;
        try { client.readDistanceEmptyRaw(context); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.SERVICE_UNAVAILABLE); }
        TM_HSCANAdapter.unavailable = false;
        int[] fuelCodes = { -1, 0, 13, 2147483647 };
        for (int code : fuelCodes) {
            TM_HSCANAdapter.fuelDisplayResult = code;
            check(client.readFuelDisplayLevelRaw(context) == code);
        }
        TM_HSCANAdapter.failFuelDisplay = true;
        try { client.readFuelDisplayLevelRaw(context); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.CALL_FAILED && e.getCause() instanceof IllegalStateException); }
        TM_HSCANAdapter.failFuelDisplay = false;
        try { client.readFuelDisplayLevelRaw(null); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.INVALID_CONTEXT); }
        TM_HSCANAdapter.unavailable = true;
        try { client.readFuelDisplayLevelRaw(context); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.SERVICE_UNAVAILABLE); }
        TM_HSCANAdapter.unavailable = false;
        HscanReadClient.Snapshot snapshot = client.read(context);
        check(snapshot.speedKmh == 42 && snapshot.odometerKm == 1234 && snapshot.sampledAtMillis > 0);
        check(client.readSpeed(context) == 42 && TM_HSCANAdapter.speedUnit == 0);
        check(client.readOdometer(context) == 1234 && TM_HSCANAdapter.odometerUnit == 1);
        HscanReadClient.FuelEconomyUnit[] units = HscanReadClient.FuelEconomyUnit.values();
        for (int i = 0; i < units.length; i++) {
            TM_HSCANAdapter.fuelEconomyResult = Float.valueOf(10.0f + i);
            check(client.readInstantFuelEconomy(context, units[i]) == 10.0f + i);
            check(TM_HSCANAdapter.fuelEconomyUnit == i);
        }
        try { client.readInstantFuelEconomy(context, null); throw new AssertionError(); }
        catch (IllegalArgumentException expected) { }
        TM_HSCANAdapter.failFuelEconomy = true;
        try { client.readInstantFuelEconomy(context, HscanReadClient.FuelEconomyUnit.KM_PER_LITER); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.CALL_FAILED); }
        TM_HSCANAdapter.failFuelEconomy = false;
        TM_HSCANAdapter.fuelEconomyResult = "invalid";
        try { client.readInstantFuelEconomy(context, HscanReadClient.FuelEconomyUnit.KM_PER_LITER); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.API_MISMATCH); }
        TM_HSCANAdapter.fuelEconomyResult = Float.valueOf(10.0f);
        TM_HSCANAdapter.failOdometer = true;
        check(client.readSpeed(context) == 42);
        try { client.readOdometer(context); throw new AssertionError(); } catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.CALL_FAILED); }
        TM_HSCANAdapter.failOdometer = false; TM_HSCANAdapter.failSpeed = true;
        check(client.readOdometer(context) == 1234);
        try { client.readSpeed(context); throw new AssertionError(); } catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.CALL_FAILED); }
        TM_HSCANAdapter.failSpeed = false;
        TM_HSCANAdapter.speedResult = "invalid";
        try { client.readSpeed(context); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.API_MISMATCH); }
        try { client.read(context); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.API_MISMATCH); }
        TM_HSCANAdapter.speedResult = Float.valueOf(42.0f);
        TM_HSCANAdapter.odometerResult = null;
        try { client.readOdometer(context); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.API_MISMATCH); }
        try { client.read(context); throw new AssertionError(); }
        catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.API_MISMATCH); }
        TM_HSCANAdapter.odometerResult = Float.valueOf(1234.0f);
        TM_HSCANAdapter.failSpeed = false; TM_HSCANAdapter.unavailable = true;
        try { client.readSpeed(context); throw new AssertionError(); } catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.SERVICE_UNAVAILABLE); }
        try { client.readSpeed(null); throw new AssertionError(); } catch (HscanReadException e) { check(e.getReason() == HscanReadException.Reason.INVALID_CONTEXT); }
        System.out.println("HSCAN independent reads and failures: passed (fake adapter)");
    }
}
