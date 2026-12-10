package org.jsapi.integration.plugin;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;
import com.hkmc.VehicleInfoManager;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.Arrays;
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
import org.jsapi.plugin.VehicleSession;
import org.jsapi.plugin.VehicleType;

/** Read-only candidate transports; eligibility does not establish OEM ABI or vehicle compatibility. */
public final class JsApi {
    private JsApi() { }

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
        java.util.Set<String> capabilities = new java.util.HashSet<String>();
        capabilities.add("vehicle.display_restriction");
        capabilities.add("hscan.connection");
        if (reason == null) {
            capabilities.addAll(TelemetryInput.hscanSignalIds(type));
            capabilities.addAll(java.util.Arrays.asList("ignition.connection", "nmode.connection",
                    "vehicle.ignition", "transmission.gear", "engine.rpm", "engine.oil_temperature", "engine.coolant_temperature",
                    "vehicle.acceleration.lateral", "vehicle.acceleration.longitudinal", "engine.power",
                    "engine.torque", "engine.boost", "vehicle.speed", "vehicle.wheel_speed.fl",
                    "vehicle.wheel_speed.fr", "vehicle.wheel_speed.rl", "vehicle.wheel_speed.rr"));
            if (type == VehicleType.JS_KR || type == VehicleType.JSN_KR) capabilities.add("micom.connection");
            if (type == VehicleType.JS_KR) capabilities.addAll(java.util.Arrays.asList("transmission.type", "transmission.dct_temperature.odd", "transmission.dct_temperature.even"));
        }
        session.setSupportedSignals(capabilities);
        session.setStatus(reason == null ? VehicleSession.Mode.NORMAL : VehicleSession.Mode.LIMITED,
                reason == null ? "Basic identity checks passed; transport and firmware ABI are unverified" : reason);
        session.attachLifecycle(new ReaderLifecycle(context, session, type, reason == null));
        return session;
    }

    static final class ReaderLifecycle implements VehicleSession.SettingsLifecycle, Runnable {
        private final VehicleSession session;
        private final Context context;
        private final VehicleType type;
        private volatile MicomReadClient micom;
        private volatile IgnitionObserver ignition;
        private volatile NModeInput nmode;
        private volatile PgsInput pgs;
        private final boolean eligible;
        private final TelemetryInput decoder;
        private final DctController dct;
        private final DctController.Clock clock;
        private final boolean startWorkers;
        private volatile boolean closed;
        private final Object inputLock = new Object();
        private volatile Boolean ignitionOn;
        private String lastTransmissionType;
        private volatile HscanMuxReader reader;
        private Thread worker;
        private Thread ticker;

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
                    if (!session.isClosed()) try { session.acceptSignal(SignalReading.available(id, value, null, unit, source, time), true); } catch (IllegalStateException ignored) { }
                }
                public void onUnavailable(String id, String source, long time) {
                    if (!session.isClosed()) try { session.acceptSignal(SignalReading.unavailable(id, source, time, SignalState.NOT_RECEIVED, null, null), true); } catch (IllegalStateException ignored) { }
                }
            }) : null;
            dct = eligible && type == VehicleType.JS_KR ? new DctController(transport, clock,
                new DctController.Sink() {
                    public void onTemperature(String id, Float value, long at) {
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
        }
        public void start() {
            if (!startWorkers) return;
            worker = new Thread(this, "jsapi-hscan-reader"); worker.setDaemon(true); worker.start();
            if (eligible) {
                if (type == VehicleType.JS_KR || type == VehicleType.JSN_KR) startMicom();
                startIgnition();
                startNMode();
                startPgs();
            }
            startRestriction();
            ticker = new Thread(new Runnable() { public void run() {
                while (!closed) {
                    try { Thread.sleep(100L); }
                    catch (InterruptedException ignored) { }
                    if (!needsHscan()) {
                        HscanMuxReader active = reader;
                        if (active != null) try { active.close(); } catch (IOException ignored) { }
                    }
                    if (!closed && !session.isClosed()) try { refreshTransmissionType(); tickDct(); session.refresh(); } catch (IllegalStateException ignored) { }
                }
            } }, "jsapi-freshness"); ticker.setDaemon(true); ticker.start();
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
                        synchronized (inputLock) {
                            decoder.disconnectHscan();
                            try { session.invalidateSource("hscan"); } catch (IllegalStateException ignored) { }
                            try { session.invalidateSource("derived.fuel"); } catch (IllegalStateException ignored) { }
                        }
                    }
                }
                if (!closed) try { Thread.sleep(1000); } catch (InterruptedException ignored) { }
            }
        }
        private void refreshTransmissionType() {
            if (!eligible || type != VehicleType.JS_KR) return;
            synchronized (inputLock) {
                VehicleSession.Settings.TransmissionType setting = session.getSettings().getTransmissionType();
                int selected = setting == VehicleSession.Settings.TransmissionType.DCT ? 1 : setting == VehicleSession.Settings.TransmissionType.MANUAL ? 2 : 0;
                long now = SystemClock.elapsedRealtime();
                String value = decoder.transmissionType(selected, now);
                if (!value.equals(lastTransmissionType)) {
                    session.acceptSignal(SignalReading.available("transmission.type", value, null, "", "derived.transmission", now), true);
                    lastTransmissionType = value;
                }
            }
        }
        public void onSettingsChanged() { refreshDct(); }
        private void refreshDct() {
            if (dct == null) return;
            synchronized (inputLock) {
                VehicleSession.Settings settings = session.getSettings();
                int selection = settings.getTransmissionType() == VehicleSession.Settings.TransmissionType.DCT ? 1
                        : settings.getTransmissionType() == VehicleSession.Settings.TransmissionType.MANUAL ? 2 : 0;
                String transmission = decoder.transmissionType(selection, clock.now());
                dct.setEnabled(DctController.permits(!closed && !session.isClosed(), Boolean.TRUE.equals(ignitionOn),
                        type == VehicleType.JS_KR, settings, transmission));
            }
        }
        private boolean needsHscan() {
            return session.isRawEnabled() || eligible && Boolean.TRUE.equals(ignitionOn);
        }

        private void report(String id, boolean ok, String code) {
            if (closed || session.isClosed()) return;
            try {
                long at = SystemClock.elapsedRealtime();
                if (ok) session.acceptSignal(SignalReading.available(id, Boolean.TRUE, null, null, "transport", at), false);
                else session.acceptSignal(SignalReading.unavailable(id, "transport", at,
                        "PERMISSION_DENIED".equals(code) ? SignalState.PERMISSION_DENIED : SignalState.ERROR, code,
                        "Candidate read-only source is unavailable"), false);
            } catch (IllegalStateException ignored) { }
        }
        private void startPgs() {
            Thread setup = new Thread(new Runnable() { public void run() {
                try {
                    PgsInput input = new PgsInput(context, new PgsInput.Callback() {
                        public void onView(int view) {
                            acceptRearView(view);
                        }
                    });
                    synchronized (ReaderLifecycle.this) {
                        if (closed) { input.close(); return; }
                        pgs = input;
                    }
                    input.start();
                } catch (LinkageError ignored) { /* HMD5 PGS ABI is unverified. */ }
                catch (RuntimeException ignored) { /* PGS permission and availability are unverified. */ }
            } }, "jsapi-pgs-setup"); setup.setDaemon(true); setup.start();
        }
        void acceptRearView(int view) {
            synchronized (inputLock) {
                if (!closed && !session.isClosed()) decoder.onRearView(view, clock.now());
            }
        }
        void acceptHscan(byte[] payload, long at) {
            synchronized (inputLock) {
                if (!closed && !session.isClosed() && decoder != null && Boolean.TRUE.equals(ignitionOn))
                    decoder.onHscanBytes(payload, at);
            }
        }
        void acceptAdditional(byte[] payload, long at) {
            synchronized (inputLock) {
                if (!closed && !session.isClosed() && Boolean.TRUE.equals(ignitionOn))
                    decoder.onNModeAdditional(payload, at);
            }
        }
        void tickDct() { refreshDct(); if (dct != null) dct.tick(); }
        private void startNMode() {
            Thread setup = new Thread(new Runnable() { public void run() {
                try {
                    NModeInput input = new NModeInput(context, new NModeInput.Callback() {
                        public void onPacket(String kind, byte[] payload) {
                            if (closed || session.isClosed() || payload == null) return;
                            long at = SystemClock.elapsedRealtime();
                            try {
                                session.acceptRaw("nmode", kind, payload, at);
                                synchronized (inputLock) {
                                    if (!Boolean.TRUE.equals(ignitionOn)) return;
                                    if ("rpm".equals(kind)) decoder.onNModeRpm(payload, at);
                                    else if ("gforce".equals(kind)) decoder.onNModeGforce(payload, at);
                                    else if ("temperatures".equals(kind)) decoder.onNModeTemperatures(payload, at);
                                    else if ("units".equals(kind) && type != VehicleType.PD_KR) decoder.onNModeUnits(payload, at);
                                    else if ("additional".equals(kind)) acceptAdditional(payload, at);
                                    else if ("wheels".equals(kind)) decoder.onNModeWheels(payload, at);
                                }
                            } catch (IllegalStateException ignored) { }
                        }
                    });
                    synchronized (ReaderLifecycle.this) {
                        if (closed) { input.close(); return; }
                        nmode = input;
                    }
                    input.start();
                    report("nmode.connection", true, null);
                } catch (LinkageError e) { report("nmode.connection", false, "ABI_UNAVAILABLE"); }
                catch (RuntimeException e) { report("nmode.connection", false, "CALL_FAILED"); }
            } }, "jsapi-nmode-setup"); setup.setDaemon(true); setup.start();
        }
        private void startRestriction() {
            Thread observer = new Thread(new Runnable() { public void run() {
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
                        if (!session.isClosed()) session.acceptSignal(SignalReading.available("vehicle.display_restriction",
                                Boolean.valueOf(((Integer) result).intValue() == 1), result, null,
                                "regulation", SystemClock.elapsedRealtime()), false);
                    } catch (Exception e) { restrictionUnavailable(); }
                    catch (LinkageError e) { restrictionUnavailable(); }
                    try { Thread.sleep(1000); } catch (InterruptedException ignored) { }
                }
            } }, "jsapi-restriction-observer"); observer.setDaemon(true); observer.start();
        }
        private void restrictionUnavailable() {
            if (closed || session.isClosed()) return;
            try { session.acceptSignal(SignalReading.unavailable("vehicle.display_restriction", "regulation",
                    SystemClock.elapsedRealtime(), SignalState.ERROR, "SERVICE_UNAVAILABLE",
                    "Restriction service or state is unverified"), false); }
            catch (IllegalStateException ignored) { }
        }
        private void startMicom() {
            Thread setup = new Thread(new Runnable() { public void run() {
                try {
                    MicomReadClient client = new MicomReadClient(context, new MicomReadClient.Callback() {
                        public void onSpeedChanged(int speed) {
                            if (closed || session.isClosed()) return;
                            long at = SystemClock.elapsedRealtime();
                            try {
                                byte[] raw = new byte[] { (byte)(speed >>> 24), (byte)(speed >>> 16), (byte)(speed >>> 8), (byte)speed };
                                session.acceptRaw("micom", "speed_int32_be", raw, at);
                                synchronized (inputLock) {
                                    if (Boolean.TRUE.equals(ignitionOn)) decoder.onMicomSpeed(speed, at);
                                }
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
                    report("micom.connection", true, null);
                } catch (MicomReadException e) { report("micom.connection", false, e.getReason().name()); }
                catch (LinkageError e) { report("micom.connection", false, "ABI_UNAVAILABLE"); }
                catch (RuntimeException e) { report("micom.connection", false, "CALL_FAILED"); }
            } }, "jsapi-micom-setup"); setup.setDaemon(true); setup.start();
        }
        private void startIgnition() {
            Thread setup = new Thread(new Runnable() { public void run() {
                try {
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
                    report("ignition.connection", true, null);
                    Boolean initial = readInitialIgnition();
                    if (initial != null) acceptIgnition(initial.booleanValue(), true);
                } catch (MicomReadException e) { report("ignition.connection", false, e.getReason().name()); }
                catch (LinkageError e) { report("ignition.connection", false, "ABI_UNAVAILABLE"); }
                catch (RuntimeException e) { report("ignition.connection", false, "CALL_FAILED"); }
            } }, "jsapi-ignition-setup"); setup.setDaemon(true); setup.start();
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
                try {
                    if (!next.equals(ignitionOn)) {
                        ignitionOn = next;
                        if (!value && dct != null) dct.setEnabled(false);
                        decoder.reset();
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

        public synchronized void close() {
            closed = true;
            if (dct != null) dct.close();
            if (reader != null) try { reader.close(); } catch (IOException ignored) { }
            if (pgs != null) try { pgs.close(); } catch (RuntimeException ignored) { } catch (LinkageError ignored) { }
            if (nmode != null) try { nmode.close(); } catch (RuntimeException ignored) { } catch (LinkageError ignored) { }
            if (micom != null) try { micom.close(); } catch (MicomReadException ignored) { }
            if (ignition != null) try { ignition.close(); } catch (MicomReadException ignored) { }
            if (worker != null) worker.interrupt();
            if (ticker != null) ticker.interrupt();
        }
    }
}
