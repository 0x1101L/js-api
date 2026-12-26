package org.jsapi.integration.plugin;

import android.content.Context;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import com.hkmc.VehicleInfoManager;
import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.net.SocketTimeoutException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.micom.MicomReadClient;
import org.jsapi.micom.MicomReadException;
import org.jsapi.micom.IgnitionObserver;
import org.jsapi.hscanmux.HscanMuxReader;
import org.jsapi.integration.telemetry.TelemetryInput;
import org.jsapi.integration.telemetry.DctController;
import org.jsapi.integration.telemetry.DctTransport;
import org.jsapi.integration.oem.DctBinderTransport;
import org.jsapi.integration.oem.NModeInput;
import org.jsapi.integration.oem.PgsInput;
import org.jsapi.integration.oem.PhoneInput;
import org.jsapi.integration.trace.TraceCapture;
import org.jsapi.integration.trace.TraceRecorder;
import org.jsapi.plugin.VehicleSession;
import org.jsapi.plugin.VehicleType;

/** Read-only candidate transports; eligibility does not establish OEM ABI or vehicle compatibility. */
public final class JsApi {
    private JsApi() { }

    /** Weak on both sides: the session itself keeps its lifecycle alive. */
    private static final Map<VehicleSession, WeakReference<ReaderLifecycle>> LIFECYCLES =
            new WeakHashMap<VehicleSession, WeakReference<ReaderLifecycle>>();

    /**
     * Diagnostic only, not an app contract. Starts recording the raw inputs of a session opened by
     * {@link #open}, and what the decoder made of them if the config asks for it. It sends nothing to the
     * vehicle. The recording ends by {@link TraceRecorder#stop}, a limit, ignition off or closing the session.
     *
     * @param directory app-private directory for the trace files
     * @param headerFields app and build values; only the allow-listed keys are written
     * @throws TraceRecorder.RefusedException ALREADY_RUNNING, SESSION_CLOSED, RETENTION_FULL or STORAGE_LOW
     */
    public static TraceRecorder startTrace(VehicleSession session, File directory, Map<String, ?> headerFields,
            TraceRecorder.Config config) throws IOException {
        ReaderLifecycle lifecycle;
        synchronized (LIFECYCLES) {
            WeakReference<ReaderLifecycle> reference = LIFECYCLES.get(session);
            lifecycle = reference == null ? null : reference.get();
        }
        if (lifecycle == null) throw new IllegalArgumentException("session was not opened by JsApi");
        return lifecycle.startTrace(directory, headerFields, config);
    }

    /**
     * {@link SignalReading#getDetail()} of a JS {@code vehicle.speed} whose unit the vehicle has not sent yet.
     * The value uses the last unit of this session, km/h at first.
     */
    public static final String DETAIL_UNIT_ASSUMED = "UNIT_ASSUMED";
    /**
     * {@link SignalReading#getDetail()} of the JS battery charge, current and temperature: the layout fits the
     * recorded drive, but no reading was compared with an instrument.
     */
    public static final String DETAIL_EXPERIMENTAL = "EXPERIMENTAL";
    private static boolean experimental(VehicleType type, String id) {
        return type == VehicleType.JS_KR && (id.equals("electrical.battery_soc") || id.startsWith("experimental.battery_"));
    }

    /** Null means the basic profile checks pass, not that the firmware or transport is verified. */
    public static String eligibilityReason(int sdk, String product, VehicleType type) {
        if (type == null) return "Vehicle profile was not selected";
        if (sdk != 17) return "Android API 17 is required";
        if (product == null || product.length() == 0) return "Build.PRODUCT is unknown";
        if (!type.name().toLowerCase(java.util.Locale.US).equals(product))
            return "Build.PRODUCT does not match the selected vehicle profile";
        return null;
    }

    public static VehicleSession open(Context context, VehicleType type, VehicleSession.Settings settings) {
        if (context == null || type == null || settings == null) throw new IllegalArgumentException("context, vehicle type and settings are required");
        VehicleSession session = new VehicleSession(type, settings, new VehicleSession.Clock() {
            public long nowMillis() { return SystemClock.elapsedRealtime(); }
        }, true);
        String reason = eligibilityReason(Build.VERSION.SDK_INT, Build.PRODUCT, type);
        session.setSupportedSignals(supportedSignals(type, reason == null));
        session.setStatus(reason == null ? VehicleSession.Mode.NORMAL : VehicleSession.Mode.LIMITED,
                reason == null ? "Basic identity checks passed; transport and firmware ABI are unverified" : reason);
        session.attachLifecycle(new ReaderLifecycle(context, session, type, reason == null));
        return session;
    }

    /** Candidate signals of a session. Listing one does not establish that the vehicle delivers it. */
    static java.util.Set<String> supportedSignals(VehicleType type, boolean eligible) {
        java.util.Set<String> capabilities = new java.util.HashSet<String>();
        capabilities.add("vehicle.display_restriction");
        capabilities.add("hscan.connection");
        if (eligible) {
            capabilities.addAll(TelemetryInput.hscanSignalIds(type));
            capabilities.addAll(TelemetryInput.nmodeSignalIds(type));
            capabilities.addAll(java.util.Arrays.asList("ignition.connection", "nmode.connection", "pgs.connection",
                    "vehicle.ignition", "vehicle.rear_view", "vehicle.speed"));
            if (type == VehicleType.JS_KR || type == VehicleType.JSN_KR) capabilities.add("micom.connection");
            if (type == VehicleType.JS_KR) capabilities.addAll(java.util.Arrays.asList("dct.connection", "transmission.type", "transmission.dct_temperature.odd", "transmission.dct_temperature.even",
                    "hfp.connection", "phone.connected", "phone.battery_level", "phone.signal_level", "phone.carrier"));
        }
        return capabilities;
    }

    /** Constructing and registering one OEM listener. */
    private abstract static class Registration {
        abstract void attempt() throws MicomReadException;
        /** Runs on the registering thread after success and may keep it busy until the session closes. */
        void connected() { }
    }

    static final class ReaderLifecycle implements VehicleSession.SettingsLifecycle,
            VehicleSession.TerminableLifecycle, Runnable {
        private final VehicleSession session;
        private final Context context;
        private final VehicleType type;
        private volatile MicomReadClient micom;
        private volatile IgnitionObserver ignition;
        private volatile NModeInput nmode;
        private volatile PgsInput pgs;
        private volatile PhoneInput phone;
        /** Last reported hands-free link state, or -1. Broadcast thread only. */
        private int phoneLink = -1;
        private Looper pgsLooper;
        /** First wait before a failed OEM registration is tried again; doubles up to {@link #RETRY_MAX_MILLIS}. */
        long retryMillis = 2000L;
        private static final long RETRY_MAX_MILLIS = 30000L;
        private final boolean eligible;
        private final TelemetryInput decoder;
        private final DctController dct;
        private final DctController.Clock clock;
        private final boolean startWorkers;
        private volatile boolean closed;
        private volatile boolean closeFinished;
        /** Threads of this session that may still call a vehicle or system service. */
        private final AtomicInteger running = new AtomicInteger();
        private final Object inputLock = new Object();
        private volatile Boolean ignitionOn;
        private String lastTransmissionType;
        private volatile HscanMuxReader reader;
        private Thread worker;
        private Thread ticker;
        private volatile TraceRecorder trace;
        private final Object traceStartLock = new Object();
        // Written under inputLock.
        private final TraceCapture capture = new TraceCapture();
        private Integer lastRearView;
        private boolean dctEnabled;
        // Ticker thread only: tick start time and whether its request was already recorded.
        private long dctTickAt;
        private boolean dctTickRecorded;

        ReaderLifecycle(Context context, final VehicleSession session, VehicleType type, boolean eligible) {
            this(context, session, type, eligible, new DctBinderTransport(), new DctController.Clock() {
                public long now() { return SystemClock.elapsedRealtime(); }
            }, true);
        }
        ReaderLifecycle(Context context, final VehicleSession session, VehicleType type, boolean eligible,
                DctTransport transport, DctController.Clock clock, boolean startWorkers) {
            this.context = context == null || context.getApplicationContext() == null ? context : context.getApplicationContext();
            this.type = type;
            this.session = session;
            this.eligible = eligible;
            this.clock = clock;
            this.startWorkers = startWorkers;
            decoder = eligible ? new TelemetryInput(type, new TelemetryInput.StateSink() {
                public void onSignal(String id, Object value, String unit, String source, long time) {
                    if (Thread.holdsLock(inputLock)) capture.onSignal(id, value, unit, source, time);
                    // The decoder calls this from inside its own locked input method.
                    String detail = "vehicle.speed".equals(id) && !TelemetryInput.CLUSTER_SPEED.equals(source)
                            && ReaderLifecycle.this.decoder.isSpeedUnitAssumed()
                            ? DETAIL_UNIT_ASSUMED
                            : experimental(ReaderLifecycle.this.type, id) ? DETAIL_EXPERIMENTAL : null;
                    if (!session.isClosed()) try { session.acceptSignal(SignalReading.state(id, value, null, unit, source, time,
                            SignalState.AVAILABLE, null, detail), true); } catch (IllegalStateException ignored) { }
                }
                public void onUnavailable(String id, String source, long time) {
                    if (Thread.holdsLock(inputLock)) capture.onUnavailable(id, source, time);
                    if (!session.isClosed()) try { session.acceptSignal(SignalReading.unavailable(id, source, time, SignalState.NOT_RECEIVED, null, null), true); } catch (IllegalStateException ignored) { }
                }
            }) : null;
            dct = eligible && type == VehicleType.JS_KR ? new DctController(observed(transport), clock,
                new DctController.Sink() {
                    public void onTemperature(String id, Float value, long at) {
                        if (Thread.holdsLock(inputLock)) capture.onTemperature(id, value, at);
                        if (session.isClosed()) return;
                        try {
                            if (value == null) session.acceptSignal(SignalReading.unavailable(id, "dct", at, SignalState.NOT_RECEIVED, null, null), true);
                            else session.acceptSignal(SignalReading.available(id, value, null, "°C", "dct", at), true);
                        } catch (IllegalStateException ignored) { }
                    }
                }) : null;
            if (decoder != null) decoder.setRawSink(new TelemetryInput.RawSink() {
                public void onRecord(int function, byte[] data, long time) {
                    if (!session.isClosed()) try {
                        session.acceptRaw("hscan_mux", String.format(java.util.Locale.US, "function_%02x", function), data, time);
                    } catch (IllegalStateException ignored) { }
                }
            });
            synchronized (LIFECYCLES) { LIFECYCLES.put(session, new WeakReference<ReaderLifecycle>(this)); }
        }

        private TraceRecorder startTrace(File directory, Map<String, ?> headerFields, TraceRecorder.Config config)
                throws IOException {
            synchronized (traceStartLock) {
                if (closed || session.isClosed()) throw new TraceRecorder.RefusedException("SESSION_CLOSED");
                if (trace != null && trace.isActive()) throw new TraceRecorder.RefusedException("ALREADY_RUNNING");
                VehicleSession.Status status = session.getStatus();
                TraceRecorder recorder = TraceRecorder.open(directory, headerFields, type.name(), status.getMode().name(),
                        status.getReason(), clock, config, startWorkers);
                synchronized (inputLock) {
                    long now = clock.now();
                    traceSetting(recorder, now);
                    recorder.barrier(now);
                    if (ignitionOn != null) recorder.input(now, "oem", "ignition_initial",
                            new byte[] { (byte) (ignitionOn.booleanValue() ? 1 : 0) }, ignitionOn, null, null);
                    if (lastRearView != null) recorder.input(now, "oem", "rear_view", int32(lastRearView.intValue()),
                            lastRearView, null, null);
                    if (dctEnabled) recorder.dctEnabled(now, true, null);
                    if (decoder != null) decoder.setObserver(recorder.recordsResults() ? capture : null);
                    trace = recorder;
                    if (decoder != null && type == VehicleType.JS_KR) queryTransmission(selection(session.getSettings()), now);
                }
                // close() may have run before the recorder was published.
                if (closed) recorder.end("SESSION_CLOSED");
                return recorder;
            }
        }

        /** The running recorder, or null. Call under inputLock. */
        private TraceRecorder tracing() {
            TraceRecorder current = trace;
            if (current != null && current.isActive()) return current;
            if (current != null) {
                // A finished trace must leave the session on its untraced paths.
                trace = null;
                if (decoder != null) decoder.setObserver(null);
            }
            return null;
        }

        /** Lock-free check used to skip trace work entirely when no trace is running. */
        private boolean traceRunning() {
            TraceRecorder current = trace;
            return current != null && current.isActive();
        }

        private void traceSetting(TraceRecorder recorder, long at) {
            VehicleSession.Settings settings = session.getSettings();
            recorder.setting(at, settings.getTransmissionType().name(), settings.isDctTemperatureEnabled(), settings.isRawEnabled());
        }

        private static byte[] int32(int value) {
            return new byte[] { (byte)(value >>> 24), (byte)(value >>> 16), (byte)(value >>> 8), (byte)value };
        }

        private static int selection(VehicleSession.Settings settings) {
            return settings.getTransmissionType() == VehicleSession.Settings.TransmissionType.DCT ? 1
                    : settings.getTransmissionType() == VehicleSession.Settings.TransmissionType.MANUAL ? 2 : 0;
        }

        private String queryTransmission(int selected, long at) {
            TraceRecorder live = tracing();
            if (live == null) return decoder.transmissionType(selected, at);
            List<TraceCapture.Event> previous = capture.begin();
            String value = null;
            List<TraceCapture.Event> events;
            try {
                value = decoder.transmissionType(selected, at);
                capture.value("transmission.type", value);
            } finally { events = capture.end(previous); }
            live.transmissionQuery(at, selected, value, events);
            return value;
        }

        /** Call under inputLock; refreshDct() unregisters the transport after releasing it. */
        private void setDct(boolean enabled) {
            boolean before = dctEnabled;
            dctEnabled = enabled && !closed;
            if (before && !dctEnabled && !closed && !session.isClosed()) try {
                session.acceptSignal(SignalReading.unavailable("dct.connection", "transport", clock.now(),
                        SignalState.NOT_RECEIVED, null, null), false);
            } catch (IllegalStateException ignored) { }
            TraceRecorder live = tracing();
            if (live == null) { dct.setEnabledDeferred(enabled); return; }
            List<TraceCapture.Event> previous = capture.begin();
            List<TraceCapture.Event> events;
            try { dct.setEnabledDeferred(enabled); }
            finally { events = capture.end(previous); }
            live.dctEnabled(clock.now(), enabled, events);
        }

        /** Passes every call through unchanged and remembers requests and replies for a running trace. */
        private DctTransport observed(final DctTransport transport) {
            return new DctTransport() {
                public void register(final Listener listener) throws Exception {
                    try {
                        transport.register(new Listener() {
                            public void onReply(byte[] response) { dctReply(listener, response); }
                        });
                    } catch (Exception e) { dctConnection(false, dctCode(e)); throw e; }
                    catch (LinkageError e) { dctConnection(false, "ABI_UNAVAILABLE"); throw e; }
                    dctConnection(true, null);
                }
                public void request(byte[] header, byte[] payload) throws Exception {
                    // Record before sending, then send with no lock held: a reply may arrive on
                    // another thread before request() returns and must be recorded after it.
                    if (traceRunning()) {
                        byte[] sent = Arrays.copyOf(header, header.length + payload.length);
                        System.arraycopy(payload, 0, sent, header.length, payload.length);
                        synchronized (inputLock) {
                            TraceRecorder live = tracing();
                            if (live != null) {
                                live.dctTick(dctTickAt, sent, Collections.<TraceCapture.Event>emptyList());
                                dctTickRecorded = true;
                            }
                        }
                    }
                    try { transport.request(header, payload); }
                    catch (Exception e) { dctConnection(false, dctCode(e)); throw e; }
                    catch (LinkageError e) { dctConnection(false, "ABI_UNAVAILABLE"); throw e; }
                }
                public void unregister() throws Exception { transport.unregister(); }
            };
        }

        /** Publishes a DCT register/request outcome; the controller still handles the failure. */
        private void dctConnection(boolean connected, String code) { report("dct.connection", connected, code); }

        private static String dctCode(Exception e) {
            if (e instanceof SecurityException) return "PERMISSION_DENIED";
            if (e instanceof IllegalStateException) return "SERVICE_UNAVAILABLE";
            return "CALL_FAILED";
        }

        private void dctReply(DctTransport.Listener listener, byte[] response) {
            if (!traceRunning()) { listener.onReply(response); return; }
            synchronized (inputLock) {
                TraceRecorder live = tracing();
                if (live == null) { listener.onReply(response); return; }
                long at = clock.now();
                List<TraceCapture.Event> previous = capture.begin();
                List<TraceCapture.Event> events;
                try { listener.onReply(response); }
                finally { events = capture.end(previous); }
                live.dctReply(at, response == null ? new byte[0] : response,
                        live.dctReplyExpected() ? events : null);
            }
        }

        public void start() {
            if (!startWorkers) return;
            worker = spawn(this, "jsapi-hscan-reader");
            if (eligible) {
                if (type == VehicleType.JS_KR || type == VehicleType.JSN_KR) startMicom();
                startIgnition();
                startNMode();
                startPgs();
                if (type == VehicleType.JS_KR) startPhone();
            }
            startRestriction();
            ticker = spawn(new Runnable() { public void run() {
                while (!closed) {
                    try { Thread.sleep(100L); }
                    catch (InterruptedException ignored) { }
                    if (!needsHscan()) {
                        HscanMuxReader active = reader;
                        if (active != null) try { active.close(); } catch (IOException ignored) { }
                    }
                    if (!closed && !session.isClosed()) try { refreshTransmissionType(); tickDct(); session.refresh(); } catch (IllegalStateException ignored) { }
                }
            } }, "jsapi-freshness");
        }
        private Thread spawn(final Runnable body, String name) {
            Thread thread = new Thread(new Runnable() { public void run() {
                try { body.run(); } finally { running.decrementAndGet(); }
            } }, name);
            thread.setDaemon(true);
            running.incrementAndGet();
            boolean started = false;
            try { thread.start(); started = true; }
            finally { if (!started) running.decrementAndGet(); }
            return thread;
        }
        public boolean isTerminated() {
            return closeFinished && running.get() == 0 && (dct == null || dct.isIdle());
        }
        public void run() {
            while (!closed) {
                if (!needsHscan()) {
                    try { Thread.sleep(200); } catch (InterruptedException ignored) { }
                    continue;
                }
                HscanMuxReader current = null;
                try {
                    // One connect per session: a stuck native connect cannot create repeated workers.
                    current = HscanMuxReader.connect();
                    synchronized (this) { if (closed) { current.close(); return; } reader = current; }
                    report("hscan.connection", true, null);
                    current.setReadTimeout(1000);
                    byte[] buffer = new byte[256];
                    while (!closed && needsHscan()) {
                        int count;
                        try { count = current.read(buffer, 0, buffer.length); }
                        catch (SocketTimeoutException timeout) { continue; }
                        if (count < 0) { report("hscan.connection", false, "STREAM_EOF"); break; }
                        if (count == 0) continue;
                        long time = SystemClock.elapsedRealtime();
                        byte[] chunk = Arrays.copyOf(buffer, count);
                        if (session.isRawEnabled() && !session.isClosed()) session.acceptRaw("hscan_mux", "chunk", chunk, time);
                        synchronized (inputLock) {
                            acceptHscan(chunk, time);
                        }
                    }
                } catch (IOException ignored) {
                    report("hscan.connection", false, "IO_ERROR");
                } catch (SecurityException ignored) {
                    report("hscan.connection", false, "PERMISSION_DENIED");
                } catch (IllegalStateException ignored) {
                    if (!closed && !session.isClosed()) throw ignored;
                } finally {
                    synchronized (this) { if (reader == current) reader = null; }
                    if (current != null) try { current.close(); } catch (IOException ignored) { }
                    if (current != null && !needsHscan() && !closed && !session.isClosed()) {
                        try {
                            session.acceptSignal(SignalReading.unavailable("hscan.connection", "transport",
                                    SystemClock.elapsedRealtime(), SignalState.NOT_RECEIVED, null, null), false);
                        } catch (IllegalStateException ignored) { }
                    }
                    if (current != null && decoder != null && !session.isClosed()) {
                        disconnectHscan();
                    }
                }
                if (!closed) try { Thread.sleep(1000); } catch (InterruptedException ignored) { }
            }
        }
        void disconnectHscan() {
            synchronized (inputLock) {
                decoder.disconnectHscan();
                TraceRecorder live = tracing();
                if (live != null) live.input(clock.now(), "ctl", "disconnect_hscan", null, null, null, null);
                try { session.invalidateSource("hscan"); } catch (IllegalStateException ignored) { }
                try { session.invalidateSource("derived.fuel"); } catch (IllegalStateException ignored) { }
            }
        }
        private void refreshTransmissionType() {
            if (!eligible || type != VehicleType.JS_KR) return;
            synchronized (inputLock) {
                VehicleSession.Settings.TransmissionType setting = session.getSettings().getTransmissionType();
                int selected = setting == VehicleSession.Settings.TransmissionType.DCT ? 1 : setting == VehicleSession.Settings.TransmissionType.MANUAL ? 2 : 0;
                long now = clock.now();
                String value = queryTransmission(selected, now);
                if (!value.equals(lastTransmissionType)) {
                    session.acceptSignal(SignalReading.available("transmission.type", value, null, "", "derived.transmission", now), true);
                    lastTransmissionType = value;
                }
            }
        }
        public void onSettingsChanged() {
            synchronized (inputLock) {
                TraceRecorder live = tracing();
                if (live != null) traceSetting(live, clock.now());
            }
            refreshDct();
        }
        private void refreshDct() {
            if (dct == null) return;
            synchronized (inputLock) {
                VehicleSession.Settings settings = session.getSettings();
                String transmission = queryTransmission(selection(settings), clock.now());
                setDct(DctController.permits(!closed && !session.isClosed(), Boolean.TRUE.equals(ignitionOn),
                        type == VehicleType.JS_KR, settings, transmission));
            }
            // Binder unregistration runs outside inputLock.
            dct.flushUnregister();
        }
        private boolean needsHscan() {
            return session.isRawEnabled() || eligible && Boolean.TRUE.equals(ignitionOn);
        }

        private void report(String id, boolean ok, String code) {
            if (closed || session.isClosed()) return;
            if (traceRunning()) synchronized (inputLock) {
                TraceRecorder live = tracing();
                String path = id.substring(0, id.indexOf('.'));
                if (live != null) live.connection(clock.now(), "ignition".equals(path) ? "oem" : path, ok, code);
            }
            try {
                long at = clock.now();
                if (ok) session.acceptSignal(SignalReading.available(id, Boolean.TRUE, null, null, "transport", at), false);
                else session.acceptSignal(SignalReading.unavailable(id, "transport", at,
                        "PERMISSION_DENIED".equals(code) ? SignalState.PERMISSION_DENIED : SignalState.ERROR, code,
                        "Candidate read-only source is unavailable"), false);
            } catch (IllegalStateException ignored) { }
        }
        /**
         * Registers one OEM listener on its own thread. The service may start after the app, so a failure is
         * reported and tried again until it works or the session closes. A missing class or method is final.
         */
        private void register(String name, final String connectionId, final Registration registration) {
            spawn(new Runnable() { public void run() {
                long delay = retryMillis;
                while (!closed && !session.isClosed()) {
                    String code;
                    boolean retry = true;
                    try {
                        registration.attempt();
                        if (closed) return;
                        report(connectionId, true, null);
                        registration.connected();
                        return;
                    } catch (MicomReadException e) {
                        code = e.getCause() instanceof SecurityException ? "PERMISSION_DENIED" : e.getReason().name();
                        if (e.getCause() instanceof LinkageError) { code = "ABI_UNAVAILABLE"; retry = false; }
                    } catch (LinkageError e) { code = "ABI_UNAVAILABLE"; retry = false; }
                    catch (SecurityException e) { code = "PERMISSION_DENIED"; }
                    catch (RuntimeException e) { code = "CALL_FAILED"; }
                    report(connectionId, false, code);
                    if (!retry || !pause(delay)) return;
                    delay = Math.min(RETRY_MAX_MILLIS, delay * 2);
                }
            } }, name);
        }
        /** Waits, or returns false as soon as the session closes. */
        private synchronized boolean pause(long millis) {
            long left = millis, until = System.nanoTime() / 1000000L + millis;
            while (!closed && left > 0) {
                try { wait(left); } catch (InterruptedException ignored) { }
                left = until - System.nanoTime() / 1000000L;
            }
            return !closed;
        }
        void startPgs() {
            // PgsManager creates a no-argument Handler while registering, so this thread needs a Looper.
            register("jsapi-pgs", "pgs.connection", new Registration() { void attempt() {
                if (Looper.myLooper() == null) Looper.prepare();
                PgsInput input = new PgsInput(context, new PgsInput.Callback() {
                    public void onView(int view) { acceptRearView(view); }
                });
                synchronized (ReaderLifecycle.this) {
                    if (closed) { input.close(); return; }
                    pgs = input;
                }
                input.start();
            }
            void connected() {
                synchronized (ReaderLifecycle.this) {
                    if (closed) return;
                    pgsLooper = Looper.myLooper();
                }
                Looper.loop();
            } });
        }
        void startPhone() {
            register("jsapi-phone-setup", "hfp.connection", new Registration() { void attempt() {
                PhoneInput input = new PhoneInput(context, new PhoneInput.Callback() {
                    public void onLink(int state) { acceptPhoneLink(state); }
                    public void onBattery(int level) { acceptPhoneBattery(level); }
                    public void onSignal(int strength, String carrier) { acceptPhoneSignal(strength, carrier); }
                });
                synchronized (ReaderLifecycle.this) {
                    if (closed) { input.close(); return; }
                    phone = input;
                }
                input.start();
            } });
        }
        // The phone is independent of the ignition and is not written to a trace.
        void acceptPhoneLink(int state) {
            phoneLink = state;
            if (state == 2) { phoneValue("phone.connected", Boolean.TRUE, Integer.valueOf(state)); return; }
            phoneValue("phone.connected", Boolean.FALSE, Integer.valueOf(state));
            // While connecting, the first levels may come before the connected state.
            if (state == 1) return;
            phoneValue("phone.battery_level", null, null);
            phoneValue("phone.signal_level", null, null);
            phoneValue("phone.carrier", null, null);
        }
        /** The Bluetooth app zeroes its levels on disconnect, so a late report must not be shown as real. */
        private boolean phoneGone() { return phoneLink == 0 || phoneLink == 3; }
        void acceptPhoneBattery(int level) {
            if (!phoneGone()) phoneLevel("phone.battery_level", level);
        }
        void acceptPhoneSignal(int strength, String carrier) {
            if (phoneGone()) return;
            phoneLevel("phone.signal_level", strength);
            String name = strength < 0 || carrier == null ? "" : carrier.trim();
            phoneValue("phone.carrier", name.length() == 0 ? null : name, null);
        }
        private void phoneLevel(String id, int level) {
            boolean valid = level >= 0 && level <= 5;
            phoneValue(id, valid ? Integer.valueOf(level) : null, Integer.valueOf(level));
            // A phone connected before this session sends no connection event; the Bluetooth app keeps
            // its levels only while a phone is connected and answers -1 otherwise.
            if (closed || session.isClosed()) return;
            try {
                if (session.getSignal("phone.connected").getValue() == null && (valid || level == -1))
                    phoneValue("phone.connected", Boolean.valueOf(valid), null);
            } catch (IllegalStateException ignored) { }
        }
        private void phoneValue(String id, Object value, Object raw) {
            if (closed || session.isClosed()) return;
            try {
                session.acceptSignal(SignalReading.state(id, value, raw, null, "hfp", clock.now(),
                        value == null ? SignalState.NOT_RECEIVED : SignalState.AVAILABLE, null, null), false);
            } catch (IllegalStateException ignored) { }
        }
        /** Why the decoder is not given an input, or null. */
        private String gate() {
            if (closed || session.isClosed()) return "SESSION_CLOSED";
            if (decoder == null) return "NOT_ELIGIBLE";
            return Boolean.TRUE.equals(ignitionOn) ? null : "IGNITION_OFF";
        }
        void acceptRearView(int view) {
            synchronized (inputLock) {
                long at = clock.now();
                String reason = closed || session.isClosed() ? "SESSION_CLOSED" : decoder == null ? "NOT_ELIGIBLE" : null;
                TraceRecorder live = tracing();
                List<TraceCapture.Event> previous = live == null ? null : capture.begin();
                List<TraceCapture.Event> events = null;
                try {
                    if (reason == null) {
                        lastRearView = Integer.valueOf(view);
                        decoder.onRearView(view, at);
                        // Kept across ignition changes, like the decoder's own copy: the OEM only reports changes.
                        try {
                            session.acceptSignal(SignalReading.available("vehicle.rear_view",
                                    Boolean.valueOf(TelemetryInput.isRearView(view)), lastRearView, null, "pgs", at), false);
                        } catch (IllegalStateException ignored) { }
                    }
                } finally { if (live != null) events = capture.end(previous); }
                if (live != null) live.input(at, "oem", "rear_view", int32(view), Integer.valueOf(view), reason, events);
            }
        }
        void acceptHscan(byte[] payload, long at) {
            synchronized (inputLock) {
                String reason = gate();
                TraceRecorder live = tracing();
                List<TraceCapture.Event> previous = live == null ? null : capture.begin();
                List<TraceCapture.Event> events = null;
                try {
                    if (reason == null) decoder.onHscanBytes(payload, at);
                } finally { if (live != null) events = capture.end(previous); }
                if (live != null) live.input(at, "hscan", "chunk", payload, null, reason, events);
            }
        }
        void acceptNMode(String kind, byte[] payload, long at) {
            boolean known = "rpm".equals(kind) || "gforce".equals(kind) || "temperatures".equals(kind)
                    || "units".equals(kind) || "additional".equals(kind) || "wheels".equals(kind);
            if (!known) return;
            synchronized (inputLock) {
                String reason = gate();
                if (reason == null && type == VehicleType.PD_KR && "units".equals(kind)) reason = "PROFILE_SKIPPED";
                TraceRecorder live = tracing();
                List<TraceCapture.Event> previous = live == null ? null : capture.begin();
                List<TraceCapture.Event> events = null;
                try {
                    if (reason == null) {
                        if ("rpm".equals(kind)) decoder.onNModeRpm(payload, at);
                        else if ("gforce".equals(kind)) decoder.onNModeGforce(payload, at);
                        else if ("temperatures".equals(kind)) decoder.onNModeTemperatures(payload, at);
                        else if ("units".equals(kind)) decoder.onNModeUnits(payload, at);
                        else if ("additional".equals(kind)) decoder.onNModeAdditional(payload, at);
                        else decoder.onNModeWheels(payload, at);
                    }
                } finally { if (live != null) events = capture.end(previous); }
                if (live != null) live.input(at, "nmode", kind, payload, null, reason, events);
            }
        }
        void acceptAdditional(byte[] payload, long at) { acceptNMode("additional", payload, at); }
        void acceptMicom(int speed, long at) {
            synchronized (inputLock) {
                String reason = gate();
                TraceRecorder live = tracing();
                List<TraceCapture.Event> previous = live == null ? null : capture.begin();
                List<TraceCapture.Event> events = null;
                try {
                    if (reason == null) decoder.onMicomSpeed(speed, at);
                } finally { if (live != null) events = capture.end(previous); }
                if (live != null) live.input(at, "micom", "speed", int32(speed), Integer.valueOf(speed), reason, events);
            }
        }
        void tickDct() {
            refreshDct();
            if (dct == null) return;
            if (!traceRunning()) { dct.tick(); return; }
            // Never hold inputLock across tick(): it may make a blocking Binder request.
            // tick() itself emits no signals; a sent request is recorded by observed().
            dctTickAt = clock.now();
            dctTickRecorded = false;
            dct.tick();
            if (dctTickRecorded) return;
            synchronized (inputLock) {
                TraceRecorder live = tracing();
                if (live != null) live.dctTick(dctTickAt, null, Collections.<TraceCapture.Event>emptyList());
            }
        }
        void startNMode() {
            register("jsapi-nmode-setup", "nmode.connection", new Registration() { void attempt() {
                NModeInput input = new NModeInput(context, new NModeInput.Callback() {
                    public void onPacket(String kind, byte[] payload) {
                        if (closed || session.isClosed() || payload == null) return;
                        long at = SystemClock.elapsedRealtime();
                        try {
                            session.acceptRaw("nmode", kind, payload, at);
                            acceptNMode(kind, payload, at);
                        } catch (IllegalStateException ignored) { }
                    }
                });
                synchronized (ReaderLifecycle.this) {
                    if (closed) { input.close(); return; }
                    nmode = input;
                }
                input.start();
            } });
        }
        private void startRestriction() {
            spawn(new Runnable() { public void run() {
                while (!closed) {
                    try {
                        Class<?> type = Class.forName("com.hkmc.regulation.RegulationActivityManager");
                        type.getMethod("getInstance", Context.class).invoke(null, context);
                        java.lang.reflect.Field field = type.getDeclaredField("sService"); field.setAccessible(true);
                        Object service = field.get(null);
                        if (service == null) throw new IllegalStateException("service unavailable");
                        java.lang.reflect.Method getStatus = service.getClass().getMethod("getStatus");
                        getStatus.setAccessible(true);
                        Object result = getStatus.invoke(service);
                        if (!(result instanceof Integer) || (((Integer) result).intValue() != 0 && ((Integer) result).intValue() != 1))
                            throw new IllegalStateException("unknown restriction value");
                        if (traceRunning()) synchronized (inputLock) {
                            TraceRecorder live = tracing();
                            if (live != null) live.restriction(clock.now(), ((Integer) result).intValue());
                        }
                        if (!session.isClosed()) session.acceptSignal(SignalReading.available("vehicle.display_restriction",
                                Boolean.valueOf(((Integer) result).intValue() == 1), result, null,
                                "regulation", clock.now()), false);
                    } catch (Exception e) { restrictionUnavailable(); }
                    catch (LinkageError e) { restrictionUnavailable(); }
                    pause(1000);
                }
            } }, "jsapi-restriction-observer");
        }
        private void restrictionUnavailable() {
            if (closed || session.isClosed()) return;
            try { session.acceptSignal(SignalReading.unavailable("vehicle.display_restriction", "regulation",
                    clock.now(), SignalState.ERROR, "SERVICE_UNAVAILABLE",
                    "Restriction service or state is unverified"), false); }
            catch (IllegalStateException ignored) { }
        }
        private void startMicom() {
            register("jsapi-micom-setup", "micom.connection", new Registration() {
                void attempt() throws MicomReadException {
                    MicomReadClient client = new MicomReadClient(context, new MicomReadClient.Callback() {
                        public void onSpeedChanged(int speed) {
                            if (closed || session.isClosed()) return;
                            long at = SystemClock.elapsedRealtime();
                            try {
                                session.acceptRaw("micom", "speed_int32_be", int32(speed), at);
                                acceptMicom(speed, at);
                            } catch (IllegalStateException ignored) { }
                        }
                        public void onGearStatus(int gear) { }
                        public void onParkingStatus(boolean parking) { }
                    });
                    synchronized (ReaderLifecycle.this) {
                        if (closed) { client.close(); return; }
                        micom = client;
                    }
                    client.start();
                }
            });
        }
        private void startIgnition() {
            register("jsapi-ignition-setup", "ignition.connection", new Registration() {
                void attempt() throws MicomReadException {
                    IgnitionObserver observer = new IgnitionObserver(context, new IgnitionObserver.Callback() {
                        public void onIgnitionChanged(boolean value) {
                            if (closed || session.isClosed()) return;
                            acceptIgnition(value, false);
                        }
                    });
                    synchronized (ReaderLifecycle.this) {
                        if (closed) { observer.close(); return; }
                        ignition = observer;
                    }
                    observer.start();
                }
                void connected() {
                    // Without a first value every vehicle input stays gated until the ignition changes.
                    for (long delay = retryMillis; ignitionOn == null && !closed; delay = Math.min(RETRY_MAX_MILLIS, delay * 2)) {
                        Boolean initial = readInitialIgnition();
                        if (initial != null) { acceptIgnition(initial.booleanValue(), true); return; }
                        if (!pause(delay)) return;
                    }
                }
            });
        }
        private Boolean readInitialIgnition() {
            try {
                VehicleInfoManager manager = VehicleInfoManager.getInstance(context);
                Object bcm = manager == null ? null : manager.getService(VehicleInfoManager.BCM_SERVICE);
                if (bcm == null) return null;
                Object value = bcm.getClass().getMethod("getIGNStatus").invoke(bcm);
                return value instanceof Boolean ? (Boolean) value : null;
            } catch (Exception unavailable) {
                return null;
            } catch (LinkageError unavailable) {
                return null;
            }
        }

        void acceptIgnition(boolean value, boolean initial) {
            long at = clock.now();
            synchronized (inputLock) {
                if (closed || session.isClosed() || (initial && ignitionOn != null)) return;
                Boolean next = Boolean.valueOf(value);
                TraceRecorder live = tracing();
                if (live != null) live.ignition(at, value, initial, null);
                try {
                    if (!next.equals(ignitionOn)) {
                        ignitionOn = next;
                        if (!value && dct != null) setDct(false);
                        decoder.reset();
                        if (live != null) live.decoderReset(at);
                        session.invalidateVehicleSignals();
                        lastTransmissionType = null;
                    }
                    session.acceptRaw("bcm", initial ? "ignition_initial" : "ignition",
                            new byte[] { (byte) (value ? 1 : 0) }, at);
                    session.acceptSignal(SignalReading.available("vehicle.ignition", next, next,
                            null, "bcm", at), true);
                } catch (IllegalStateException ignored) { }
            }
            refreshDct();
        }

        public void close() {
            try { release(); } finally { closeFinished = true; }
        }
        private synchronized void release() {
            closed = true;
            TraceRecorder current = trace;
            if (current != null) current.end("SESSION_CLOSED");
            if (dct != null) dct.close();
            if (reader != null) try { reader.close(); } catch (IOException ignored) { }
            if (pgs != null) try { pgs.close(); } catch (RuntimeException ignored) { } catch (LinkageError ignored) { }
            if (phone != null) try { phone.close(); } catch (RuntimeException ignored) { }
            if (nmode != null) try { nmode.close(); } catch (RuntimeException ignored) { } catch (LinkageError ignored) { }
            if (micom != null) try { micom.close(); } catch (MicomReadException ignored) { }
            if (ignition != null) try { ignition.close(); } catch (MicomReadException ignored) { }
            if (pgsLooper != null) pgsLooper.quit();
            notifyAll();
            if (worker != null) worker.interrupt();
            if (ticker != null) ticker.interrupt();
        }
    }
}
