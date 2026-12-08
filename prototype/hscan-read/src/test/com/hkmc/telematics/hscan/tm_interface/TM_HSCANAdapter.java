package com.hkmc.telematics.hscan.tm_interface;
import android.content.Context;
import android.os.Looper;
import java.util.concurrent.CountDownLatch;
public class TM_HSCANAdapter {
    public static int addMilCalls;
    public static int removeMilCalls;
    public static boolean failMilAdd;
    public static boolean failMilRemove;
    public static boolean addMilOnMainLooper;
    public static boolean removeMilOnMainLooper;
    public static CountDownLatch addMilEntered;
    public static CountDownLatch allowMilAdd;
    public static com.hkmc.telematics.hscan.tm_interface.milListener.HSMILListener milListener;

    public void addMILStatusListener(android.content.Context context,
            com.hkmc.telematics.hscan.tm_interface.milListener.HSMILListener listener) {
        addMilCalls++;
        addMilOnMainLooper = Looper.myLooper() == Looper.getMainLooper();
        milListener = listener;
        if (addMilEntered != null) addMilEntered.countDown();
        if (allowMilAdd != null) {
            try {
                allowMilAdd.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("MIL add interrupted", e);
            }
        }
        if (failMilAdd) throw new IllegalStateException("MIL add failed");
    }

    public void removeMILStatusListener(
            com.hkmc.telematics.hscan.tm_interface.milListener.HSMILListener listener) {
        if (milListener != listener) throw new AssertionError("listener identity changed");
        removeMilCalls++;
        removeMilOnMainLooper = Looper.myLooper() == Looper.getMainLooper();
        if (failMilRemove) throw new IllegalStateException("MIL remove failed");
        milListener = null;
    }
    public static boolean unavailable, failSpeed, failOdometer, failFuelEconomy;
    public static boolean failFuelDisplay, failDistanceEmpty, failGearPosition;
    public static boolean failLowFuelWarn;
    public static byte lowFuelWarnResult;
    public static boolean failEngineRunningTime;
    public static long engineRunningTimeResult;
    public static int gearPositionResult;
    public static int distanceEmptyResult;
    public static int fuelDisplayResult;
    public static byte fuelEconomyUnit = -1;
    public static Object fuelEconomyResult = Float.valueOf(10.0f);
    public static Object speedResult = Float.valueOf(42.0f), odometerResult = Float.valueOf(1234.0f);
    public static byte speedUnit = -1, odometerUnit = -1;
    public static TM_HSCANAdapter getDefaultAdapter(Context context) { return unavailable ? null : new TM_HSCANAdapter(); }
    public byte getLowFuelWarn() { if (failLowFuelWarn) throw new IllegalStateException("low fuel warn"); return lowFuelWarnResult; }
    public long getEngineRunningTime() { if (failEngineRunningTime) throw new IllegalStateException("engine running time"); return engineRunningTimeResult; }
    public int getGearPosition() { if (failGearPosition) throw new IllegalStateException("gear position"); return gearPositionResult; }
    public int getDistanceEmptyInfo() { if (failDistanceEmpty) throw new IllegalStateException("distance empty"); return distanceEmptyResult; }
    public int getFuelDispLvl() { if (failFuelDisplay) throw new IllegalStateException("fuel display"); return fuelDisplayResult; }
    public Object getCarSpeed(byte unit) { speedUnit = unit; if (failSpeed) throw new IllegalStateException("speed"); return speedResult; }
    public Object getOdometer(byte unit) { odometerUnit = unit; if (failOdometer) throw new IllegalStateException("odometer"); return odometerResult; }
    public Object getCurrentFuelEconomy(byte unit) { fuelEconomyUnit = unit; if (failFuelEconomy) throw new IllegalStateException("fuel economy"); return fuelEconomyResult; }
}
