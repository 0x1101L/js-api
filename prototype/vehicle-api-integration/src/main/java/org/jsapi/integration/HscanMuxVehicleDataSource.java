package org.jsapi.integration;

import java.io.IOException;
import java.net.SocketTimeoutException;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;
import org.jsapi.hscanmux.HscanMuxReader;

/** Bounded one-read HSCAN socket access probe; raw bytes are never retained or logged. */
final class HscanMuxVehicleDataSource extends BaseVehicleDataSource {
    static final String BYTES_RECEIVED = "hscan_mux.bytes_received";
    private volatile HscanMuxReader reader;
    private volatile SignalReading<?> lastReading;
    private boolean started;

    HscanMuxVehicleDataSource() {
        super("hscan-mux-read", new String[] { BYTES_RECEIVED });
    }

    public synchronized void start() {
        if (started || getStatus().getState() == SourceStatus.State.CLOSED) return;
        started = true;
        setStatus(SourceStatus.State.INITIALIZING, "CONNECTING",
                "A bounded abstract-local-socket connection is in progress.");
        Thread probe = new Thread(new Runnable() {
            public void run() { readOnce(); }
        }, "js-api-hscan-mux-probe");
        probe.setDaemon(true);
        probe.start();
    }

    public SignalReading<?> readSignal(String signalId) {
        if (!supports(signalId)) return unsupported(signalId);
        SignalReading<?> value = lastReading;
        return value == null ? state(signalId, SignalState.NOT_RECEIVED,
                "CONNECT_OR_READ_PENDING", "Socket access probe has not completed.") : value;
    }

    public synchronized void close() {
        if (getStatus().getState() == SourceStatus.State.CLOSED) return;
        HscanMuxReader current = reader;
        if (current != null) {
            try { current.close(); }
            catch (IOException e) {
                setStatus(SourceStatus.State.ERROR, IntegrationErrors.code(e),
                        "HSCAN socket close failed.");
                return;
            }
        }
        setStatus(SourceStatus.State.CLOSED, null, null);
    }

    private void readOnce() {
        HscanMuxReader current = null;
        boolean connected = false;
        try {
            current = HscanMuxReader.connect(750);
            reader = current;
            connected = true;
            current.setReadTimeout(1250);
            byte[] bytes = new byte[256];
            int count = current.read(bytes, 0, bytes.length);
            if (count < 0) {
                lastReading = state(BYTES_RECEIVED, SignalState.NOT_RECEIVED, "STREAM_EOF",
                        "Socket closed before returning a data chunk.");
            } else {
                lastReading = SignalReading.available(BYTES_RECEIVED, Integer.valueOf(count),
                        null, "bytes in one stream chunk; frame boundaries unknown",
                        getSourceId(), System.currentTimeMillis());
            }
            markReady(count > 0 ? "Socket connected and returned a byte chunk; payload was discarded."
                    : "Socket connected; no payload value is asserted.");
        } catch (SocketTimeoutException e) {
            lastReading = state(BYTES_RECEIVED, SignalState.NOT_RECEIVED,
                    connected ? "READ_TIMEOUT" : "CONNECT_TIMEOUT",
                    "Bounded socket operation timed out.");
            setStatus(connected ? SourceStatus.State.READY : SourceStatus.State.UNAVAILABLE,
                    connected ? "READ_TIMEOUT" : "CONNECT_TIMEOUT",
                    connected ? "Socket connected but no bytes arrived before timeout."
                            : "Abstract socket connection timed out.");
        } catch (SecurityException e) {
            lastReading = state(BYTES_RECEIVED, SignalState.PERMISSION_DENIED,
                    "PERMISSION_DENIED", "Socket access was denied.");
            setStatus(SourceStatus.State.PERMISSION_DENIED, "PERMISSION_DENIED",
                    "Socket access was denied.");
        } catch (IOException e) {
            String code = IntegrationErrors.code(e);
            lastReading = state(BYTES_RECEIVED, SignalState.ERROR, code,
                    "HSCAN socket connection or read failed.");
            setStatus(SourceStatus.State.ERROR, code, "HSCAN socket connection or read failed.");
        } catch (RuntimeException e) {
            String code = IntegrationErrors.code(e);
            lastReading = state(BYTES_RECEIVED, IntegrationErrors.signalState(e), code,
                    "HSCAN socket probe failed.");
            setStatus(IntegrationErrors.sourceState(e), code, "HSCAN socket probe failed.");
        } finally {
            if (current != null) {
                try { current.close(); } catch (IOException ignored) { }
                if (reader == current) reader = null;
            }
            SignalReading<?> value = lastReading;
            if (value != null) publish(value);
        }
    }
}
