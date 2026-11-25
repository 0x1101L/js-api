package org.jsapi.hscanmux;
import android.net.LocalSocket;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class HscanMuxReaderTest {
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
    private static void waitClosed(LocalSocket socket) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!socket.closed && System.nanoTime() < end) Thread.sleep(2);
        check(socket.closed && socket.closeCount == 1);
    }
    private static void reset(int mode) {
        LocalSocket.mode = mode;
        LocalSocket.gate = new CountDownLatch(0);
        LocalSocket.closeGate = new CountDownLatch(0);
        LocalSocket.closeEntered = new CountDownLatch(1);
    }
    private static void cancelWithBlockedClose(final boolean interrupt) throws Exception {
        reset(2);
        LocalSocket.gate = new CountDownLatch(1);
        LocalSocket.closeGate = new CountDownLatch(1);
        final boolean[] correct = new boolean[1];
        final CountDownLatch returned = new CountDownLatch(1);
        Thread caller = new Thread(new Runnable() { public void run() {
            try { HscanMuxReader.connect(interrupt ? 5000 : 80); }
            catch (SocketTimeoutException e) { correct[0] = !interrupt; }
            catch (IOException e) { correct[0] = interrupt && Thread.currentThread().isInterrupted(); }
            finally { returned.countDown(); }
        }});
        caller.setDaemon(true);
        LocalSocket previous = LocalSocket.latest;
        caller.start();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (LocalSocket.latest == previous && System.nanoTime() < deadline) Thread.sleep(2);
        check(LocalSocket.latest != previous);
        LocalSocket socket = LocalSocket.latest;
        try {
            if (interrupt) caller.interrupt();
            check(returned.await(2, TimeUnit.SECONDS) && correct[0]);
            check(socket.closeCount == 0); // Worker is still inside connect.
            LocalSocket.gate.countDown();
            check(LocalSocket.closeEntered.await(2, TimeUnit.SECONDS));
            check(caller.getState() == Thread.State.TERMINATED && !socket.closed);
        } finally {
            LocalSocket.gate.countDown(); LocalSocket.closeGate.countDown();
        }
        waitClosed(socket);
    }
    private static void failureWithBlockedClose() throws Exception {
        reset(1); LocalSocket.closeGate = new CountDownLatch(1);
        final CountDownLatch returned = new CountDownLatch(1);
        final boolean[] failed = new boolean[1];
        Thread caller = new Thread(new Runnable() { public void run() {
            try { HscanMuxReader.connect(1000); }
            catch (IOException e) { failed[0] = "connect failure".equals(e.getMessage()); }
            finally { returned.countDown(); }
        }});
        caller.setDaemon(true); caller.start();
        try {
            check(LocalSocket.closeEntered.await(2, TimeUnit.SECONDS));
            check(returned.await(2, TimeUnit.SECONDS) && failed[0]);
            check(!LocalSocket.latest.closed);
        } finally { LocalSocket.closeGate.countDown(); }
        waitClosed(LocalSocket.latest);
    }
    private static void raceHandoff() throws Exception {
        for (int i = 0; i < 60; i++) {
            reset(2); LocalSocket.gate = new CountDownLatch(1);
            final HscanMuxReader[] result = new HscanMuxReader[1];
            final IOException[] failure = new IOException[1];
            LocalSocket previous = LocalSocket.latest;
            Thread caller = new Thread(new Runnable() { public void run() {
                try { result[0] = HscanMuxReader.connect(15); }
                catch (IOException e) { failure[0] = e; }
            }});
            caller.start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (LocalSocket.latest == previous && System.nanoTime() < deadline) Thread.sleep(1);
            check(LocalSocket.latest != previous);
            LocalSocket socket = LocalSocket.latest;
            if (i % 3 == 0) Thread.sleep(18);
            else if (i % 3 == 1) Thread.sleep(14);
            LocalSocket.gate.countDown();
            caller.join(2000); check(!caller.isAlive());
            if (result[0] != null) {
                check(failure[0] == null && socket.closeCount == 0);
                result[0].close();
            } else check(failure[0] instanceof SocketTimeoutException);
            waitClosed(socket);
        }
    }
    public static void main(String[] args) throws Exception {
        reset(0);
        HscanMuxReader reader = HscanMuxReader.connect(1000);
        LocalSocket socket = LocalSocket.latest;
        reader.setReadTimeout(23); check(socket.timeout == 23);
        byte[] bytes = new byte[2];
        check(reader.read(bytes, 0, 2) == 2 && bytes[0] == 1 && bytes[1] == 2);
        check(reader.read(bytes, 0, 2) == 1 && bytes[0] == 3);
        check(reader.read(bytes, 0, 2) == -1);
        reader.close(); reader.close(); check(socket.closed && socket.closeCount == 1);
        try { reader.read(bytes, 0, 1); throw new AssertionError(); } catch (IOException expected) { }
        try { HscanMuxReader.connect(0); throw new AssertionError(); } catch (IllegalArgumentException expected) { }
        for (int mode : new int[]{1, 3}) {
            reset(mode);
            try { HscanMuxReader.connect(1000); throw new AssertionError(); } catch (IOException expected) { }
            waitClosed(LocalSocket.latest);
        }
        reset(4);
        reader = HscanMuxReader.connect(); reader.setReadTimeout(1);
        try { reader.read(bytes, 0, 1); throw new AssertionError(); } catch (SocketTimeoutException expected) { }
        reader.close();
        cancelWithBlockedClose(false);
        cancelWithBlockedClose(true);
        failureWithBlockedClose();
        raceHandoff();
        System.out.println("HSCAN mux host behavior: passed");
    }
}
