package org.jsapi.hscanmux;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;

/** Read-only byte stream client for the candidate hscan_mux endpoint. */
public final class HscanMuxReader implements Closeable {
    private static final String SOCKET_NAME = "hscan_mux";
    private final LocalSocket socket;
    private final InputStream input;
    private volatile boolean closed;

    private HscanMuxReader(LocalSocket socket) throws IOException {
        this.socket = socket;
        this.input = socket.getInputStream();
    }

    /** Legacy blocking connection; call off the UI thread. */
    public static HscanMuxReader connect() throws IOException {
        LocalSocket socket = new LocalSocket();
        try {
            open(socket);
            return new HscanMuxReader(socket);
        } catch (IOException e) {
            closeQuietly(socket);
            throw e;
        } catch (RuntimeException e) {
            closeQuietly(socket);
            throw e;
        }
    }

    /** Bounds caller wait in milliseconds. A timed-out OS connect may finish later. */
    public static HscanMuxReader connect(int timeoutMillis) throws IOException {
        if (timeoutMillis <= 0) throw new IllegalArgumentException("timeout must be positive");
        final ConnectAttempt attempt = new ConnectAttempt(new LocalSocket());
        Thread worker = new Thread(attempt, "hscan-mux-connect");
        worker.setDaemon(true);
        try {
            worker.start();
        } catch (RuntimeException e) {
            closeQuietly(attempt.socket);
            throw e;
        }
        long deadline = System.nanoTime() + (long) timeoutMillis * 1000000L;
        synchronized (attempt) {
            while (!attempt.done) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    attempt.abandoned = true;
                    break;
                }
                try {
                    attempt.wait(remaining / 1000000L, (int) (remaining % 1000000L));
                } catch (InterruptedException e) {
                    attempt.abandoned = true;
                    attempt.notifyAll();
                    Thread.currentThread().interrupt();
                    throw new IOException("connection interrupted", e);
                }
            }
            if (attempt.abandoned) {
                attempt.notifyAll();
                throw new SocketTimeoutException("hscan_mux connection timed out");
            }
            if (attempt.failure != null) throw attempt.failure;
            if (attempt.runtimeFailure != null) throw attempt.runtimeFailure;
            attempt.claimed = true;
            attempt.notifyAll();
            return attempt.reader;
        }
    }

    private static void open(LocalSocket socket) throws IOException {
        socket.connect(new LocalSocketAddress(SOCKET_NAME, LocalSocketAddress.Namespace.ABSTRACT));
    }

    private static final class ConnectAttempt implements Runnable {
        final LocalSocket socket;
        boolean done;
        boolean abandoned;
        boolean claimed;
        HscanMuxReader reader;
        IOException failure;
        RuntimeException runtimeFailure;
        ConnectAttempt(LocalSocket socket) { this.socket = socket; }
        public void run() {
            HscanMuxReader result = null;
            IOException error = null;
            RuntimeException runtimeError = null;
            try {
                open(socket);
                result = new HscanMuxReader(socket);
            } catch (IOException e) {
                error = e;
            } catch (RuntimeException e) {
                runtimeError = e;
            }
            boolean cleanup;
            boolean interrupted = false;
            synchronized (this) {
                reader = result;
                failure = error;
                runtimeFailure = runtimeError;
                done = true;
                notifyAll();
                // Success is not transferred until the caller acknowledges it.
                while (error == null && runtimeError == null && !claimed && !abandoned) {
                    try {
                        wait();
                    } catch (InterruptedException e) {
                        interrupted = true;
                    }
                }
                cleanup = !claimed;
            }
            // Socket operations never run under the handoff monitor.
            if (cleanup) closeQuietly(socket);
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    /** Set a per-read timeout; zero restores an unlimited wait. */
    public void setReadTimeout(int timeoutMillis) throws IOException {
        if (timeoutMillis < 0) throw new IllegalArgumentException("timeout must not be negative");
        if (closed) throw new IOException("reader is closed");
        socket.setSoTimeout(timeoutMillis);
    }

    /** Reads a stream chunk, not necessarily a complete frame; -1 means EOF. */
    public int read(byte[] buffer, int offset, int length) throws IOException {
        if (closed) throw new IOException("reader is closed");
        return input.read(buffer, offset, length);
    }

    /** May be called from another thread to request interruption of a blocked read. */
    @Override public synchronized void close() throws IOException {
        if (!closed) {
            closed = true;
            socket.close();
        }
    }

    private static void closeQuietly(LocalSocket socket) {
        try { socket.close(); } catch (IOException ignored) { }
    }
}
