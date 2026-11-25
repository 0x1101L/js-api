package com.hkmc.micom;

import android.content.Context;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class VehicleInfoManager {
    public static VehicleInfoManager instance;
    public VehicleInfoListener listener;
    public boolean failRemove;
    public boolean initialCallback;
    public static boolean sendInitial;
    public static boolean crossThreadCallback;
    public boolean crossThreadRemoveCallback;
    public CountDownLatch addEntered;
    public CountDownLatch continueAdd;
    public int removes;

    public VehicleInfoManager(Context context) {
        instance = this;
        initialCallback = sendInitial;
    }
    public void addListener(VehicleInfoListener value) {
        listener = value;
        if (addEntered != null) {
            addEntered.countDown();
            try {
                if (!continueAdd.await(2, TimeUnit.SECONDS)) throw new IllegalStateException("add timed out");
            } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
        if (crossThreadCallback) {
            final VehicleInfoListener target = value;
            Thread thread = new Thread(new Runnable() {
                public void run() { target.onVehicleSpeedChanged(42); }
            });
            thread.setDaemon(true);
            thread.start();
            try { thread.join(500); }
            catch (InterruptedException e) { throw new IllegalStateException(e); }
            if (thread.isAlive()) throw new IllegalStateException("callback blocked during add");
        }
        if (initialCallback) value.onVehicleSpeedChanged(17);
    }
    public void removeListener(VehicleInfoListener value) {
        removes++;
        if (crossThreadRemoveCallback) {
            final VehicleInfoListener target = value;
            Thread thread = new Thread(new Runnable() {
                public void run() { target.onVehicleSpeedChanged(99); }
            });
            thread.setDaemon(true);
            thread.start();
            try { thread.join(500); }
            catch (InterruptedException e) { throw new IllegalStateException(e); }
            if (thread.isAlive()) throw new IllegalStateException("callback blocked during remove");
        }
        if (failRemove) throw new IllegalStateException("remove failed");
        if (listener == value) listener = null;
    }
    public int getVehicleSpeed() { return 17; }
}
