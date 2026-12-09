package org.jsapi.micom;

import android.content.Context;
import com.hkmc.VehicleInfoManager;
import com.hkmc.bcm.BCMManager;
import com.hkmc.bcm.BCMPowerListener;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class IgnitionObserverTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        final int[] callbacks = {0};
        BCMManager manager = new BCMManager();
        VehicleInfoManager.service = manager;
        IgnitionObserver observer = new IgnitionObserver(new Context(), new IgnitionObserver.Callback() {
            public void onIgnitionChanged(boolean value) { callbacks[0]++; }
        });
        check(observer.getLastValue() == null, "initial value must be unknown");
        observer.start();
        observer.start();
        check(manager.adds == 1 && observer.getLastValue() == null, "start must register once");
        BCMPowerListener saved = manager.listener;
        saved.onIgnitionChanged(false);
        check(Boolean.FALSE.equals(observer.getLastValue()) && callbacks[0] == 1, "false callback");
        saved.onIgnitionChanged(true);
        check(Boolean.TRUE.equals(observer.getLastValue()) && callbacks[0] == 2, "true callback");
        manager.failRemove = true;
        try { observer.close(); throw new AssertionError("remove failure hidden"); }
        catch (MicomReadException expected) { check(expected.getReason() == MicomReadException.Reason.CALL_FAILED, "remove reason"); }
        saved.onIgnitionChanged(false);
        check(callbacks[0] == 2 && Boolean.TRUE.equals(observer.getLastValue()), "closed callbacks ignored");
        manager.failRemove = false;
        observer.close();
        observer.close();
        check(manager.removes == 2 && manager.listener == null, "remove retry and idempotence");

        final IgnitionObserver[] duringStart = new IgnitionObserver[1];
        BCMManager immediate = new BCMManager();
        immediate.initial = Boolean.FALSE;
        VehicleInfoManager.service = immediate;
        duringStart[0] = new IgnitionObserver(new Context(), new IgnitionObserver.Callback() {
            public void onIgnitionChanged(boolean value) {
                try { duringStart[0].close(); }
                catch (MicomReadException e) { throw new AssertionError(e); }
            }
        });
        duringStart[0].start();
        check(immediate.listener == null && immediate.removes == 1, "close during registration");

        BCMManager partial = new BCMManager();
        partial.failAdd = true;
        partial.failRemove = true;
        VehicleInfoManager.service = partial;
        IgnitionObserver failing = new IgnitionObserver(new Context(), new IgnitionObserver.Callback() {
            public void onIgnitionChanged(boolean value) { }
        });
        try { failing.start(); throw new AssertionError("add failure hidden"); }
        catch (MicomReadException expected) { check(expected.getReason() == MicomReadException.Reason.CALL_FAILED, "add reason"); }
        try { failing.start(); throw new AssertionError("partial registration treated as started"); }
        catch (MicomReadException expected) { check(partial.adds == 1, "duplicate partial registration"); }
        partial.failRemove = false;
        failing.close();
        check(partial.listener == null, "partial registration cleanup");
        BCMManager crossThread = new BCMManager();
        crossThread.crossThreadCallback = true;
        VehicleInfoManager.service = crossThread;
        IgnitionObserver crossObserver = new IgnitionObserver(new Context(), new IgnitionObserver.Callback() {
            public void onIgnitionChanged(boolean value) { }
        });
        crossObserver.start();
        check(Boolean.TRUE.equals(crossObserver.getLastValue()), "cross-thread initial callback");
        crossThread.crossThreadRemoveCallback = true;
        crossObserver.close();
        check(Boolean.TRUE.equals(crossObserver.getLastValue()), "remove callback ignored");
        final IgnitionObserver[] crossClosing = new IgnitionObserver[1];
        BCMManager crossCloseManager = new BCMManager();
        crossCloseManager.crossThreadCallback = true;
        VehicleInfoManager.service = crossCloseManager;
        crossClosing[0] = new IgnitionObserver(new Context(), new IgnitionObserver.Callback() {
            public void onIgnitionChanged(boolean value) {
                try { crossClosing[0].close(); }
                catch (MicomReadException e) { throw new AssertionError(e); }
            }
        });
        crossClosing[0].start();
        check(crossCloseManager.listener == null && crossCloseManager.removes == 1,
                "cross-thread close during registration is cleaned up");
        final BCMManager racingManager = new BCMManager();
        racingManager.addEntered = new CountDownLatch(1);
        racingManager.continueAdd = new CountDownLatch(1);
        VehicleInfoManager.service = racingManager;
        final IgnitionObserver racing = new IgnitionObserver(new Context(), new IgnitionObserver.Callback() {
            public void onIgnitionChanged(boolean value) { }
        });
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
        System.out.println("Ignition observer host fake lifecycle checks: passed");
    }
}
