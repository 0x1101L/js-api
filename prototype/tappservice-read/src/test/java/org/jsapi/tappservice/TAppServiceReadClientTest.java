package org.jsapi.tappservice;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class TAppServiceReadClientTest {
    private static final class FakeContext extends Context {
        private ServiceConnection activeConnection;
        private ServiceConnection lastConnection;
        private int bindCount;
        private int unbindCount;
        private boolean blockNextUnbind;
        private boolean failNextUnbind;
        private final boolean returnNullApplicationContext;
        private CountDownLatch unbindEntered;
        private CountDownLatch finishUnbind;

        FakeContext(boolean returnNullApplicationContext) {
            this.returnNullApplicationContext = returnNullApplicationContext;
        }

        public Context getApplicationContext() {
            return returnNullApplicationContext ? null : this;
        }

        public synchronized boolean bindService(
                Intent intent, ServiceConnection connection, int flags) {
            bindCount++;
            activeConnection = connection;
            lastConnection = connection;
            return true;
        }

        public void unbindService(ServiceConnection connection) {
            CountDownLatch entered;
            CountDownLatch finish;
            boolean fail;
            synchronized (this) {
                unbindCount++;
                entered = blockNextUnbind ? unbindEntered : null;
                finish = blockNextUnbind ? finishUnbind : null;
                blockNextUnbind = false;
                fail = failNextUnbind;
                failNextUnbind = false;
            }
            if (entered != null) {
                entered.countDown();
                await(finish, "unblock fake unbind");
            }
            if (fail) throw new IllegalStateException("fake unbind failed");
            synchronized (this) {
                if (activeConnection == connection) activeConnection = null;
            }
        }

        synchronized void failNextUnbind() { failNextUnbind = true; }

        synchronized void blockNextUnbind(CountDownLatch entered, CountDownLatch finish) {
            blockNextUnbind = true;
            unbindEntered = entered;
            finishUnbind = finish;
        }

        synchronized boolean hasActiveConnection() { return activeConnection != null; }
        synchronized ServiceConnection lastConnection() { return lastConnection; }
        synchronized int bindCount() { return bindCount; }
        synchronized int unbindCount() { return unbindCount; }
    }

    private static final class FakeBinder implements IBinder {
        public boolean transact(int code, Parcel data, Parcel reply, int flags) {
            return true;
        }
    }

    public static void main(String[] args) throws Exception {
        final FakeContext context = new FakeContext(true);
        final int[] connectedCallbacks = new int[1];
        final TAppServiceReadClient client = new TAppServiceReadClient(context,
                new TAppServiceReadClient.Listener() {
                    public void onConnected() { connectedCallbacks[0]++; }
                    public void onDisconnected() { }
                });
        check(client.bind(), "first bind should succeed");
        ServiceConnection firstConnection = context.lastConnection();

        final CountDownLatch unbindEntered = new CountDownLatch(1);
        final CountDownLatch finishUnbind = new CountDownLatch(1);
        context.blockNextUnbind(unbindEntered, finishUnbind);
        final Throwable[] closeFailure = new Throwable[1];
        Thread closeThread = new Thread(new Runnable() {
            public void run() {
                try { client.close(); }
                catch (Throwable failure) { closeFailure[0] = failure; }
            }
        });
        closeThread.start();
        await(unbindEntered, "close to enter unbind");

        final CountDownLatch bindStarted = new CountDownLatch(1);
        final CountDownLatch bindFinished = new CountDownLatch(1);
        final boolean[] secondBind = new boolean[1];
        final Throwable[] bindFailure = new Throwable[1];
        Thread bindThread = new Thread(new Runnable() {
            public void run() {
                bindStarted.countDown();
                try { secondBind[0] = client.bind(); }
                catch (Throwable failure) { bindFailure[0] = failure; }
                finally { bindFinished.countDown(); }
            }
        });
        bindThread.start();
        await(bindStarted, "second bind to start");
        check(awaitBlockedAtBind(bindThread, context), "new bind must wait for prior unbind");

        finishUnbind.countDown();
        closeThread.join(2000);
        bindThread.join(2000);
        check(!closeThread.isAlive() && !bindThread.isAlive(), "binding operations should finish");
        check(closeFailure[0] == null, "close should not fail");
        check(bindFailure[0] == null && secondBind[0], "second bind should succeed");
        check(context.bindCount() == 2, "expected two bind calls");
        check(context.unbindCount() == 1, "expected one unbind call before final close");
        check(context.hasActiveConnection(), "second binding must remain active");

        ServiceConnection staleConnection = context.lastConnection();
        firstConnection.onServiceConnected(
                new ComponentName("test", "service"), new FakeBinder());
        check(!client.isConnected(), "callback from an earlier bind must be ignored");
        check(connectedCallbacks[0] == 0, "stale callback must not notify the listener");

        staleConnection.onServiceConnected(
                new ComponentName("test", "service"), new FakeBinder());
        check(client.isConnected(), "current binding callback should set the binder");
        check(connectedCallbacks[0] == 1, "current callback should notify the listener");
        client.close();
        staleConnection.onServiceConnected(
                new ComponentName("test", "service"), new FakeBinder());
        check(!client.isConnected(), "late callback after close must not restore the binder");
        check(connectedCallbacks[0] == 1, "callback after close must not notify the listener");
        check(!context.hasActiveConnection(), "final close should release the active binding");
        check(context.unbindCount() == 2, "repeated close should not unbind twice");
        verifyUnbindFailureCanBeRetried();
        System.out.println("TAppService binding lifecycle: passed");
    }

    private static void verifyUnbindFailureCanBeRetried() {
        FakeContext context = new FakeContext(false);
        TAppServiceReadClient client = new TAppServiceReadClient(context, null);
        check(client.bind(), "bind before retry test should succeed");
        context.failNextUnbind();
        try {
            client.close();
            throw new AssertionError("failed unbind was hidden");
        } catch (IllegalStateException expected) {
            // The original failure remains visible to the consumer.
        }

        try {
            client.bind();
            throw new AssertionError("bind should wait for successful cleanup");
        } catch (IllegalStateException expected) {
            // A pending release must not be replaced with a new binding.
        }

        client.close();
        check(context.unbindCount() == 2, "close should retry the failed unbind");
        check(!context.hasActiveConnection(), "retry should release the original binding");
        check(client.bind(), "bind should resume after cleanup succeeds");
        client.close();
    }

    private static boolean awaitBlockedAtBind(Thread thread, FakeContext context) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (System.nanoTime() < deadline) {
            if (context.bindCount() > 1) return false;
            if (thread.getState() == Thread.State.BLOCKED) return true;
            Thread.yield();
        }
        return false;
    }

    private static void await(CountDownLatch latch, String description) {
        try {
            if (!latch.await(2, TimeUnit.SECONDS)) throw new AssertionError(description + " timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(description + " interrupted");
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
