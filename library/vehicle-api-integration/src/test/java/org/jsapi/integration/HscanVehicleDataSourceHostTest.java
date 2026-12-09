package org.jsapi.integration;

import android.content.Context;
import com.hkmc.telematics.hscan.tm_interface.TM_HSCANAdapter;
import com.hkmc.telematics.hscan.tm_interface.milListener.HSMILListener;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.jsapi.core.SourceStatus;

/** Host regression for source close while listener registration is pending. */
final class HscanVehicleDataSourceHostTest {
    private static int checks;

    static int run() throws Exception {
        final HscanVehicleDataSource source = new HscanVehicleDataSource(new Context());
        final CountDownLatch addEntered = new CountDownLatch(1);
        final CountDownLatch allowAdd = new CountDownLatch(1);
        final CountDownLatch startReturned = new CountDownLatch(1);
        final CountDownLatch closeReturned = new CountDownLatch(1);
        final AtomicReference<Throwable> failure = new AtomicReference<Throwable>();

        TM_HSCANAdapter.addMilCalls = 0;
        TM_HSCANAdapter.removeMilCalls = 0;
        TM_HSCANAdapter.failMilAdd = false;
        TM_HSCANAdapter.failMilRemove = false;
        TM_HSCANAdapter.addMilEntered = addEntered;
        TM_HSCANAdapter.allowMilAdd = allowAdd;
        TM_HSCANAdapter.addMilOnMainLooper = false;
        TM_HSCANAdapter.removeMilOnMainLooper = false;

        Thread starter = new Thread(new Runnable() {
            public void run() {
                try {
                    source.start();
                } catch (Throwable e) {
                    failure.compareAndSet(null, e);
                } finally {
                    startReturned.countDown();
                }
            }
        }, "hscan-source-start-test");
        starter.setDaemon(true);

        Thread closer = new Thread(new Runnable() {
            public void run() {
                try {
                    source.close();
                } catch (Throwable e) {
                    failure.compareAndSet(null, e);
                } finally {
                    closeReturned.countDown();
                }
            }
        }, "hscan-source-close-test");
        closer.setDaemon(true);

        try {
            starter.start();
            check(addEntered.await(5, TimeUnit.SECONDS),
                    "HSCAN listener registration runs after main-looper listener construction");
            closer.start();
            check(closeReturned.await(2, TimeUnit.SECONDS),
                    "source close returns while start waits for adapter registration");
        } finally {
            allowAdd.countDown();
            starter.join(5000);
            if (closer.isAlive()) closer.join(5000);
            TM_HSCANAdapter.addMilEntered = null;
            TM_HSCANAdapter.allowMilAdd = null;
        }

        check(startReturned.await(5, TimeUnit.SECONDS),
                "source start finishes after main-looper registration is released");
        if (failure.get() != null) {
            AssertionError error = new AssertionError("HSCAN lifecycle failed");
            error.initCause(failure.get());
            throw error;
        }
        equal(Integer.valueOf(1), Integer.valueOf(TM_HSCANAdapter.addMilCalls),
                "source registers one MIL listener");
        equal(Integer.valueOf(1), Integer.valueOf(TM_HSCANAdapter.removeMilCalls),
                "close during start unregisters the listener after registration completes");
        check(HSMILListener.lastConstructedOnMainLooper,
                "MIL listener is constructed on a prepared main looper");
        check(!TM_HSCANAdapter.addMilOnMainLooper,
                "MIL listener registration stays on the source start caller");
        check(!TM_HSCANAdapter.removeMilOnMainLooper,
                "MIL listener removal stays on the source start caller");
        equal(SourceStatus.State.CLOSED, source.getStatus().getState(),
                "close during start leaves the HSCAN source closed");
        return checks;
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static void equal(Object expected, Object actual, String message) {
        checks++;
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(message + ": expected=" + expected + ", actual=" + actual);
        }
    }
}
