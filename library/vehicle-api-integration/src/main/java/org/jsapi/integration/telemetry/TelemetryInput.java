package org.jsapi.integration.telemetry;

import org.jsapi.integration.telemetry.js.JsBodySignals;
import org.jsapi.plugin.VehicleType;

/** Packet-to-signal bridge. Timestamps must be nonnegative monotonic milliseconds. */
public final class TelemetryInput {
    public interface Sink { void onSignal(String signalId, Object value, String unit, String source, long receivedAt); }
    public interface StateSink extends Sink { void onUnavailable(String signalId, String source, long receivedAt); }
    /** Accepted, fully validated HSCAN records, before semantic decoding. */
    public interface RawSink { void onRecord(int function, byte[] data, long receivedAt); }
    /** Optional diagnostics for frame tracing. Setting it never changes what is decoded. */
    public interface Observer {
        void frame(boolean accepted, String reason, int type, int count);
        void discard(int bytes);
        void record(int function, byte[] data, boolean accepted, String reason);
        void inputRejected(String reason);
        /** Announces why the next onUnavailable call for this signal and source happens. */
        void unavailableReason(String signalId, String source, String reason);
    }
    private static final String[] IDS = {
        "engine.rpm", "engine.oil_temperature", "engine.coolant_temperature",
        "vehicle.wheel_speed.fl", "vehicle.wheel_speed.fr", "vehicle.wheel_speed.rl", "vehicle.wheel_speed.rr",
        "vehicle.speed", null, "engine.throttle", "chassis.brake_pressure", "vehicle.acceleration.lateral",
        "vehicle.acceleration.longitudinal", "chassis.steering_angle", "environment.ambient_temperature",
        "engine.power", "engine.torque", "engine.boost", "tire.pressure.fl", "tire.pressure.fr",
        "tire.pressure.rl", "tire.pressure.rr", "chassis.tcs_state", "chassis.esc_state", "chassis.abs_state",
        "electrical.battery_soc", "electrical.battery_voltage", "chassis.steering_rate", null,
        "engine.intake_temperature", "driver.accelerator_pedal", "chassis.tcs_enabled", "chassis.esc_enabled",
        "chassis.abs_warning", "cluster.average_fuel_economy", "cluster.range"
    };
    /** Decoder paths only; receipt depends on vehicle and valid packets. Excludes N-mode and MICOM. */
    public static java.util.List<String> hscanSignalIds(VehicleType type) {
        if (type == null) throw new IllegalArgumentException("type required");
        int[] indexes = type == VehicleType.JSN_KR
            ? new int[] {3,4,5,6,22,23,24,25,26,27,29}
            : type == VehicleType.PD_KR
            ? new int[] {0,1,2,7,9,10,11,12,13,14,15,16,17,18,19,20,21,25,26,27,29,30,31,32,33}
            : new int[] {1,2,7,9,10,11,12,13,14,17,18,19,20,21,25,26,27,29,30,31,32,33,34,35};
        java.util.List<String> ids = new java.util.ArrayList<String>();
        for (int i : indexes) ids.add(IDS[i]);
        if (type != VehicleType.JSN_KR) { ids.add("transmission.selector"); ids.add("transmission.gear"); }
        if (type == VehicleType.JS_KR) { ids.add("drive.mode"); ids.add("experimental.fuel_economy"); ids.addAll(java.util.Arrays.asList(JsBodySignals.IDS)); }
        return java.util.Collections.unmodifiableList(ids);
    }
    /** N-mode listener paths only, with the same caveat. Ambient temperature arrives in the units packet, which PD skips. */
    public static java.util.List<String> nmodeSignalIds(VehicleType type) {
        if (type == null) throw new IllegalArgumentException("type required");
        java.util.List<String> ids = new java.util.ArrayList<String>();
        for (int i : new int[] {0,1,2,3,4,5,6,9,10,11,12,13,15,16,17,18,19,20,21}) ids.add(IDS[i]);
        ids.add("transmission.gear");
        if (type != VehicleType.PD_KR) ids.add(IDS[Telemetry.AMBIENT]);
        return java.util.Collections.unmodifiableList(ids);
    }
    /** Views treated as the rear camera screen. Dashboard's rule; the OEM meaning of the codes is unverified. */
    public static boolean isRearView(int view) { return view == 1 || view == 3; }
    /**
     * Source of a JS speed that the cluster's HSCAN record confirmed or supplied while MICOM was quiet. Not named
     * hscan: a session prefers that source over MICOM, but here the later of the two must win.
     */
    public static final String CLUSTER_SPEED = "cluster.speed";
    /** Source of a JS outside temperature taken from HSCAN before the first units packet. */
    public static final String CLIMATE_AMBIENT = "climate.ambient";
    private final VehicleType type;
    private int rearView;
    private final Sink sink;
    private RawSink rawSink;
    private Observer observer;
    private final Telemetry telemetry = new Telemetry();
    private final JsBodySignals body = new JsBodySignals();
    private final JsBodySignals.Sink bodySink = new JsBodySignals.Sink() {
        public void signal(String id, Object value, String unit, long at) { TelemetryInput.this.signal(id, value, unit, "hscan", at); }
        public void unavailable(String id, long at) { TelemetryInput.this.unavailable(id, "hscan", at, "INVALID_SAMPLE"); }
    };
    private final HscanFrameDecoder frame;
    private final long[] counts = new long[IDS.length];
    private long lastHscanAt = -1;
    private long lastFuelAt = -1;
    public TelemetryInput(VehicleType type, Sink sink) {
        if (type == null || sink == null) throw new IllegalArgumentException("type and sink required");
        this.type = type; this.sink = sink;
        telemetry.profile(type == VehicleType.PD_KR, type == VehicleType.JS_KR, type == VehicleType.JSN_KR);
        HscanProfile.Kind profile = type == VehicleType.JS_KR ? HscanProfile.Kind.JS : type == VehicleType.PD_KR ? HscanProfile.Kind.PD : HscanProfile.Kind.JSN;
        frame = new HscanFrameDecoder(new HscanFrameDecoder.Sink() {
            public void record(int function, byte[] data, long at) {
                if (rawSink != null) rawSink.onRecord(function, data.clone(), at);
                if (TelemetryInput.this.type == VehicleType.JS_KR) telemetry.hscanJs(0xc7, function, data, at);
                else if (TelemetryInput.this.type == VehicleType.PD_KR) telemetry.hscanPd(0xc7, function, data, at);
                else telemetry.hscanJsn(0xc7, function, data, at);
                publish(at, "hscan");
                if (TelemetryInput.this.type == VehicleType.JS_KR) body.receive(function, data, at, bodySink);
                if (TelemetryInput.this.type == VehicleType.JS_KR && function == 0x22) { lastFuelAt = at; publishFuel(at); }
                if (TelemetryInput.this.type == VehicleType.JS_KR && function == 4 && data.length == 8) {
                    Telemetry.JsDriveMode mode = telemetry.jsDriveMode(at);
                    if (mode != Telemetry.JsDriveMode.UNKNOWN) signal("drive.mode", mode.name(), "", "hscan", at);
                    else unavailable("drive.mode", "hscan", at, "UNKNOWN_MODE");
                }
            }
        }, profile);
    }
    public synchronized void setRawSink(RawSink sink) { rawSink = sink; }
    public synchronized void setObserver(Observer value) { observer = value; frame.observe(value); }
    /** Drops a partly assembled HSCAN frame without touching decoded state. */
    public synchronized void resetFrameAssembly() { frame.reset(); }
    public synchronized void onHscanBytes(byte[] bytes, long at) {
        if (bytes == null) throw new IllegalArgumentException("bytes required");
        if (at < 0 || at < lastHscanAt) {
            if (observer != null) observer.inputRejected("OUT_OF_ORDER_TIME");
            return;
        }
        lastHscanAt = at;
        frame.accept(bytes, 0, bytes.length, at);
    }
    public synchronized void onMicomSpeed(int raw, long at) { if (at >= 0) { telemetry.speed(raw, at); publish(at, "micom"); if (lastFuelAt >= 0) publishFuel(at); } }
    /** JS only: true until a units packet arrives. Speed then uses the last known unit, km/h at first. */
    public synchronized boolean isSpeedUnitAssumed() { return telemetry.jsSpeedUnitAssumed(); }
    public synchronized void onNModeUnits(byte[] data, long at) {
        if (at < 0) return;
        boolean assumed = telemetry.jsSpeedUnitAssumed();
        boolean standIn = assumed && telemetry.sample(Telemetry.AMBIENT, at).seen;
        Telemetry.Sample before = telemetry.sample(7, at);
        telemetry.units(data, at);
        Telemetry.Sample speed = telemetry.sample(7, at);
        String source = type == VehicleType.PD_KR ? "hscan" : "micom";
        if (before.valid && !speed.valid) {
            unavailable("vehicle.speed", source, at, "UNITS_INVALID");
        } else if (speed.valid && !telemetry.jsSpeedFromCluster() && (assumed || !before.valid || before.value != speed.value)) {
            // The unit changed or was confirmed under a speed that is still current: same receipt, new reading.
            signal("vehicle.speed", Float.valueOf(speed.value), Telemetry.UNITS[7], source, at - speed.ageMs);
        }
        if (lastFuelAt >= 0 && (before.valid != speed.valid || assumed)) publishFuel(at);
        publish(at, "nmode");
        // The stand-in never expires, so it must not come back after a later invalid packet.
        if (standIn) unavailable(IDS[Telemetry.AMBIENT], CLIMATE_AMBIENT, at, "UNITS_RECEIVED");
    }
    public synchronized void onNModeRpm(byte[] data, long at) { if (at >= 0) { telemetry.rpm(data, at); telemetry.calculateObserved(at); publish(at, "nmode"); } }
    public synchronized void onNModeTemperatures(byte[] data, long at) { if (at >= 0) { telemetry.temperatures(data, at); publish(at, "nmode"); } }
    public synchronized void onNModeGforce(byte[] data, long at) { if (at >= 0) { telemetry.gforce(data, at); telemetry.calculateObserved(at); publish(at, "nmode"); } }
    public synchronized void onNModeWheels(byte[] data, long at) { if (at >= 0) { telemetry.wheels(data, at); publish(at, "nmode"); } }
    public synchronized void onRearView(int view, long at) {
        if (at < 0) return;
        rearView = view;
        telemetry.rearView(view);
        if (isRearView(view)) {
            unavailable("transmission.gear", "nmode", at, "REAR_VIEW");
            unavailable("transmission.gear", "hscan", at, "REAR_VIEW");
        }
    }
    public synchronized void onNModeAdditional(byte[] data, long at) { if (at >= 0) { telemetry.additional(data, at); publish(at, "nmode"); } }
    public synchronized void reset() { frame.reset(); body.clear(); telemetry.clear(); telemetry.rearView(rearView); java.util.Arrays.fill(counts, 0); lastHscanAt = -1; lastFuelAt = -1; }
    public synchronized String transmissionType(int setting, long at) {
        telemetry.jsTransmissionSetting(setting);
        if (setting == 1) return "DCT";
        if (setting == 2) return "MANUAL";
        return telemetry.dctTemperatures(at).dctEstimate ? "DCT" : "UNKNOWN";
    }
    public synchronized void disconnectHscan() {
        frame.reset();
        body.clear();
        lastHscanAt = -1;
        lastFuelAt = -1;
        if (type == VehicleType.JS_KR) { telemetry.clearJsTirePressure(); telemetry.resetFuelTrial(); }
    }
    private void unavailable(String id, String source, long at, String reason) {
        if (!(sink instanceof StateSink)) return;
        if (observer != null) observer.unavailableReason(id, source, reason);
        ((StateSink) sink).onUnavailable(id, source, at);
    }
    /**
     * Combined values (gear pair, power, torque, boost, trial fuel) carry the time of their oldest input. That can be
     * before an invalid sample that they follow; the session accepts them and expires them from that time.
     */
    private void signal(String id, Object value, String unit, String source, long at) {
        sink.onSignal(id, value, unit, source, at);
    }
    /**
     * Publishes selector and gear as two signals. A selector without a gear clears the old gear first, so the two
     * read together in one {@code VehicleSession.getSignals} call never show a gear left over from before it.
     */
    private void publishGear(int raw, long sampleAt, long at, String source) {
        // Pair time, not delivery time: a repeated selector must not refresh an old gear receipt.
        boolean paired = raw >= 101 && raw <= 107 || raw >= 201 && raw <= 207;
        if (paired) {
            signal("transmission.selector", raw > 200 ? "M" : "D", "", source, sampleAt);
            signal("transmission.gear", Integer.valueOf(raw % 100), "", source, sampleAt);
        } else if (raw >= 1 && raw <= 7) {
            signal("transmission.gear", Integer.valueOf(raw), "", source, sampleAt);
        } else if (raw >= -5 && raw <= -1) {
            unavailable("transmission.gear", "hscan", at, raw >= -3 ? "SELECTOR_PRN" : "SELECTOR_ONLY");
            if (raw >= -3) unavailable("transmission.gear", "nmode", at, "SELECTOR_PRN");
            signal("transmission.selector", Telemetry.gearLabel(raw), "", source, sampleAt);
        }
    }
    private void publishFuel(long at) {
        float value = telemetry.jsFuelTrial(at);
        Telemetry.Sample speed = telemetry.sample(7, at);
        if (Float.isNaN(value) || Float.isInfinite(value) || !speed.valid) {
            unavailable("experimental.fuel_economy", "derived.fuel", at, "FUEL_INPUT");
        } else {
            signal("experimental.fuel_economy", Float.valueOf(value), "km/L", "derived.fuel", Math.min(lastFuelAt, at - speed.ageMs));
        }
    }
    private void publish(long at, String source) {
        for (int i = 0; i < IDS.length; i++) {
            Telemetry.Sample sample = telemetry.sample(i, at);
            if (sample.receivedCount == counts[i]) continue;
            counts[i] = sample.receivedCount;
            String sampleSource = i >= Telemetry.POWER && i <= Telemetry.BOOST && "nmode".equals(source) ? "derived"
                    : i == 7 && telemetry.jsSpeedFromCluster() ? CLUSTER_SPEED
                    : i == Telemetry.AMBIENT && type == VehicleType.JS_KR && "hscan".equals(source) ? CLIMATE_AMBIENT : source;
            if (!sample.valid || Float.isNaN(sample.value) || Float.isInfinite(sample.value)) {
                if (i == 8) {
                    unavailable("transmission.gear", source, at, "INVALID_SAMPLE");
                    if ("hscan".equals(source))
                        unavailable("transmission.selector", source, at, "INVALID_SAMPLE");
                } else if (IDS[i] != null)
                    unavailable(IDS[i], sampleSource, at, "INVALID_SAMPLE");
                continue;
            }
            long sampleAt = at - sample.ageMs;
            if (i == 8) {
                publishGear((int) sample.value, sampleAt, at, source);
            } else if (IDS[i] != null) {
                float value = Telemetry.displayValue(i, sample.value);
                signal(IDS[i], Float.valueOf(value), Telemetry.UNITS[i], sampleSource, sampleAt);
            }
        }
    }
}
