package org.jsapi.micom;

import android.content.Context;
import com.hkmc.micom.VehicleInfoManager;
import com.hkmc.micom.VehicleInfoListener;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class MicomSpeedLifecycleTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        final MicomReadClient[] client = new MicomReadClient[1];
        final int[] callbacks = {0};
        VehicleInfoManager.sendInitial = true;
        client[0] = new MicomReadClient(new Context(), new MicomReadClient.Callback() {
            public void onSpeedChanged(int speed) {
                callbacks[0]++;
                try { client[0].close(); }
                catch (MicomReadException e) { throw new AssertionError(e); }
            }
            public void onGearStatus(int gear) { }
            public void onParkingStatus(boolean parking) { }
        });
        check(client[0].getLastSpeedRaw() == null, "speed starts without a callback value");
        client[0].start();
        check(callbacks[0] == 1 && VehicleInfoManager.instance.listener == null,
                "close during registration must remove listener");

        VehicleInfoManager.sendInitial = false;
        client[0] = new MicomReadClient(new Context(), new MicomReadClient.Callback() {
            public void onSpeedChanged(int speed) { callbacks[0]++; }
            public void onGearStatus(int gear) { }
            public void onParkingStatus(boolean parking) { }
        });
        client[0].start();
        VehicleInfoManager manager = VehicleInfoManager.instance;
        VehicleInfoListener saved = manager.listener;
        saved.onVehicleSpeedChanged(17);
        check(client[0].readSpeedKmh().speedKmh == 17 && callbacks[0] == 2, "speed delivered");
        check(Integer.valueOf(17).equals(client[0].getLastSpeedRaw()), "last callback speed retained");
        manager.failRemove = true;
        try { client[0].close(); throw new AssertionError("remove failure hidden"); }
        catch (MicomReadException expected) { check(expected.getReason() == MicomReadException.Reason.CALL_FAILED, "remove reason"); }
        saved.onVehicleSpeedChanged(18);
        check(callbacks[0] == 2 && Integer.valueOf(17).equals(client[0].getLastSpeedRaw()), "closed callback ignored");
        manager.failRemove = false;
        client[0].close();
        client[0].close();
        check(manager.removes == 2 && manager.listener == null, "remove retry and idempotence");
        VehicleInfoManager.crossThreadCallback = true;
        MicomReadClient crossClient = new MicomReadClient(new Context(), new MicomReadClient.Callback() {
            public void onSpeedChanged(int speed) { }
            public void onGearStatus(int gear) { }
            public void onParkingStatus(boolean parking) { }
        });
        crossClient.start();
        check(Integer.valueOf(42).equals(crossClient.getLastSpeedRaw()), "cross-thread initial speed");
        VehicleInfoManager.instance.crossThreadRemoveCallback = true;
        crossClient.close();
        check(Integer.valueOf(42).equals(crossClient.getLastSpeedRaw()), "remove callback ignored");
        final MicomReadClient[] crossClosing = new MicomReadClient[1];
        crossClosing[0] = new MicomReadClient(new Context(), new MicomReadClient.Callback() {
            public void onSpeedChanged(int speed) {
                try { crossClosing[0].close(); }
                catch (MicomReadException e) { throw new AssertionError(e); }
            }
            public void onGearStatus(int gear) { }
            public void onParkingStatus(boolean parking) { }
        });
        crossClosing[0].start();
        check(VehicleInfoManager.instance.listener == null && VehicleInfoManager.instance.removes == 1,
                "cross-thread close during registration is cleaned up");
        VehicleInfoManager.crossThreadCallback = false;
        final MicomReadClient racing = new MicomReadClient(new Context(), new MicomReadClient.Callback() {
            public void onSpeedChanged(int speed) { }
            public void onGearStatus(int gear) { }
            public void onParkingStatus(boolean parking) { }
        });
        final VehicleInfoManager racingManager = VehicleInfoManager.instance;
        racingManager.addEntered = new CountDownLatch(1);
        racingManager.continueAdd = new CountDownLatch(1);
        final AtomicReference<Throwable> failure = new AtomicReference<Throwable>();
        Thread starter = new Thread(new Runnable() {
            public void run() { try { racing.start(); } catch (Throwable e) { failure.set(e); } }
        });
        starter.setDaemon(true);
        starter.start();
        check(racingManager.addEntered.await(1, TimeUnit.SECONDS), "registration entered");
        racing.close();
        racing.close();
        check(racingManager.removes == 0, "cleanup waits for registration to finish");
        racingManager.continueAdd.countDown();
        starter.join(1000);
        check(!starter.isAlive() && failure.get() == null && racingManager.removes == 1
                && racingManager.listener == null, "racing close cleans up exactly once");
        System.out.println("MICOM speed observer host fake lifecycle checks: passed");
    }
}
