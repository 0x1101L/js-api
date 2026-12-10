package org.jsapi.integration.telemetry;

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
            : new int[] {1,2,9,10,11,12,13,17,18,19,20,21,25,26,27,29,30,31,32,33,34,35};
        java.util.List<String> ids = new java.util.ArrayList<String>();
        for (int i : indexes) ids.add(IDS[i]);
        if (type != VehicleType.JSN_KR) { ids.add("transmission.selector"); ids.add("transmission.gear"); }
        if (type == VehicleType.JS_KR) { ids.add("drive.mode"); ids.add("experimental.fuel_economy"); }
        return java.util.Collections.unmodifiableList(ids);
    }
    private final VehicleType type;
    private int rearView;
    private final Sink sink;
    private RawSink rawSink;
    private Observer observer;
    private final Telemetry telemetry = new Telemetry();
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
                if (TelemetryInput.this.type == VehicleType.JS_KR && function == 0x22) { lastFuelAt = at; publishFuel(at); }
                if (TelemetryInput.this.type == VehicleType.JS_KR && function == 4) {
                    Telemetry.JsDriveMode mode = telemetry.jsDriveMode(at);
                    if (mode != Telemetry.JsDriveMode.UNKNOWN) TelemetryInput.this.sink.onSignal("drive.mode", mode.name(), "", "hscan", at);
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
    public synchronized void onNModeUnits(byte[] data, long at) {
        if (at < 0) return;
        boolean speedWasValid = telemetry.sample(7, at).valid;
        telemetry.units(data, at);
        if (speedWasValid && !telemetry.sample(7, at).valid && sink instanceof StateSink) {
            String source = type == VehicleType.PD_KR ? "hscan" : "micom";
            unavailable("vehicle.speed", source, at, "UNITS_INVALID");
        }
        publish(at, "nmode");
    }
    public synchronized void onNModeRpm(byte[] data, long at) { if (at >= 0) { telemetry.rpm(data, at); telemetry.calculateObserved(at); publish(at, "nmode"); } }
    public synchronized void onNModeTemperatures(byte[] data, long at) { if (at >= 0) { telemetry.temperatures(data, at); publish(at, "nmode"); } }
    public synchronized void onNModeGforce(byte[] data, long at) { if (at >= 0) { telemetry.gforce(data, at); telemetry.calculateObserved(at); publish(at, "nmode"); } }
    public synchronized void onNModeWheels(byte[] data, long at) { if (at >= 0) { telemetry.wheels(data, at); publish(at, "nmode"); } }
    public synchronized void onRearView(int view, long at) {
        if (at < 0) return;
        rearView = view;
        telemetry.rearView(view);
        if ((view == 1 || view == 3) && sink instanceof StateSink) {
            unavailable("transmission.gear", "nmode", at, "REAR_VIEW");
            unavailable("transmission.gear", "hscan", at, "REAR_VIEW");
        }
    }
    public synchronized void onNModeAdditional(byte[] data, long at) { if (at >= 0) { telemetry.additional(data, at); publish(at, "nmode"); } }
    public synchronized void reset() { frame.reset(); telemetry.clear(); telemetry.rearView(rearView); java.util.Arrays.fill(counts, 0); lastHscanAt = -1; lastFuelAt = -1; }
    public synchronized String transmissionType(int setting, long at) {
        telemetry.jsTransmissionSetting(setting);
        if (setting == 1) return "DCT";
        if (setting == 2) return "MANUAL";
        return telemetry.dctTemperatures(at).dctEstimate ? "DCT" : "UNKNOWN";
    }
    public synchronized void disconnectHscan() {
        frame.reset();
        lastHscanAt = -1;
        lastFuelAt = -1;
        if (type == VehicleType.JS_KR) { telemetry.clearJsTirePressure(); telemetry.resetFuelTrial(); }
    }
    private void unavailable(String id, String source, long at, String reason) {
        if (observer != null) observer.unavailableReason(id, source, reason);
        ((StateSink) sink).onUnavailable(id, source, at);
    }
    private void publishFuel(long at) {
        float value = telemetry.jsFuelTrial(at);
        Telemetry.Sample speed = telemetry.sample(7, at);
        if (Float.isNaN(value) || Float.isInfinite(value) || !speed.valid) {
            if (sink instanceof StateSink) unavailable("experimental.fuel_economy", "derived.fuel", at, "FUEL_INPUT");
        } else {
            sink.onSignal("experimental.fuel_economy", Float.valueOf(value), "km/L", "derived.fuel", Math.min(lastFuelAt, at - speed.ageMs));
        }
    }
    private void publish(long at, String source) {
        for (int i = 0; i < IDS.length; i++) {
            Telemetry.Sample sample = telemetry.sample(i, at);
            if (sample.receivedCount == counts[i]) continue;
            counts[i] = sample.receivedCount;
            String sampleSource = i >= Telemetry.POWER && i <= Telemetry.BOOST && "nmode".equals(source) ? "derived" : source;
            if (!sample.valid || Float.isNaN(sample.value) || Float.isInfinite(sample.value)) {
                String id = i == 8 ? "transmission.gear" : IDS[i];
                if (id != null && sink instanceof StateSink)
                    unavailable(id, sampleSource, at, "INVALID_SAMPLE");
                continue;
            }
            long sampleAt = at - sample.ageMs;
            if (i == 8) {
                int raw = (int) sample.value;
                String label = Telemetry.gearLabel(raw);
                if (raw >= 101 && raw <= 107 || raw >= 201 && raw <= 207) {
                    sink.onSignal("transmission.selector", label.substring(0, 1), "", source, at);
                    sink.onSignal("transmission.gear", Integer.valueOf(raw % 100), "", source, at);
                } else if (raw >= 1 && raw <= 7) sink.onSignal("transmission.gear", Integer.valueOf(raw), "", source, at);
                else if (!"—".equals(label)) {
                    if (("P".equals(label) || "R".equals(label) || "N".equals(label)) && sink instanceof StateSink) {
                        unavailable("transmission.gear", "hscan", at, "SELECTOR_PRN");
                        unavailable("transmission.gear", "nmode", at, "SELECTOR_PRN");
                    }
                    sink.onSignal("transmission.selector", label, "", source, at);
                }
            } else if (IDS[i] != null) {
                float value = Telemetry.displayValue(i, sample.value);
                sink.onSignal(IDS[i], Float.valueOf(value), Telemetry.UNITS[i], sampleSource, sampleAt);
            }
        }
    }
}
