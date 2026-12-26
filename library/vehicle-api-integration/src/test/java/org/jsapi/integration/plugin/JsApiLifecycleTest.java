package org.jsapi.integration.plugin;

import android.content.Context;
import com.hkmc.micom.NModeManager;
import com.hkmc.pgs.PgsManager;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.integration.telemetry.DctController;
import org.jsapi.integration.telemetry.DctTransport;
import org.jsapi.integration.trace.TraceReader;
import org.jsapi.integration.trace.TraceRecorder;
import org.jsapi.integration.trace.TraceReplayer;
import org.jsapi.plugin.VehicleSession;
import org.jsapi.plugin.VehicleType;

/** Exercises the production lifecycle with a deterministic clock and transport. */
public final class JsApiLifecycleTest {
    private static final class Time implements DctController.Clock, VehicleSession.Clock {
        long now = 100;
        public long now() { return now; }
        public long nowMillis() { return now; }
    }
    private static final class Fake implements DctTransport {
        int registrations, removals, requests;
        Listener listener;
        /** When set, request() answers from another thread and waits for it, like a Binder service may. */
        byte[] crossThreadReply;
        volatile boolean replyFinished;
        /** When set, request() throws it, like a Binder call refused by the service. */
        Exception requestFailure;
        public void register(Listener value) { registrations++; listener = value; }
        public void unregister() { removals++; listener = null; }
        public void request(byte[] header, byte[] payload) throws Exception {
            requests++;
            if (requestFailure != null) throw requestFailure;
            final byte[] answer = crossThreadReply;
            if (answer == null) return;
            replyFinished = false;
            Thread reply = new Thread(new Runnable() { public void run() {
                listener.onReply(answer);
                replyFinished = true;
            } });
            reply.start();
            reply.join(2000L);
        }
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private static byte[] selector(int value) {
        byte[] frame = new byte[264];
        int[] header = {255,11,142,1,139,199,1,0,199,1,0,0x1d,8,0,value};
        for (int i = 0; i < header.length; i++) frame[i] = (byte) header[i];
        for (int i = 0; i < 263; i++) frame[263] ^= frame[i];
        return frame;
    }
    public static void run() {
        Time time = new Time();
        Fake fake = new Fake();
        VehicleSession.Settings base = VehicleSession.Settings.profileDefaults(false)
                .withTransmissionType(VehicleSession.Settings.TransmissionType.DCT);
        VehicleSession session = new VehicleSession(VehicleType.JS_KR, base, time, false);
        session.setStatus(VehicleSession.Mode.NORMAL, null);
        JsApi.ReaderLifecycle lifecycle = new JsApi.ReaderLifecycle(null, session, VehicleType.JS_KR,
                true, fake, time, false);
        session.attachLifecycle(lifecycle);
        lifecycle.acceptIgnition(true, false);
        lifecycle.tickDct();
        check(fake.requests == 0 && fake.listener == null, "disabled does not send");
        VehicleSession.Settings enabled = base.withDctTemperatureEnabled(true);
        session.updateSettings(enabled);
        lifecycle.tickDct();
        check(fake.requests == 1 && fake.registrations == 1 && fake.listener != null, "setting starts DCT");
        session.updateSettings(base);
        check(fake.removals == 1 && fake.listener == null, "setting off unregisters");
        time.now += 10000;
        lifecycle.tickDct();
        check(fake.requests == 1, "setting off stops requests");
        session.updateSettings(enabled);
        lifecycle.tickDct();
        check(fake.requests == 2 && fake.registrations == 2, "setting on restarts");
        session.updateSettings(enabled.withTransmissionType(VehicleSession.Settings.TransmissionType.MANUAL));
        check(fake.removals == 2 && fake.listener == null, "manual unregisters");
        time.now += 10000;
        lifecycle.tickDct();
        check(fake.requests == 2, "manual stops requests");
        session.updateSettings(enabled);
        lifecycle.tickDct();
        check(fake.requests == 3 && fake.registrations == 3, "DCT restarts after manual");

        byte[] gear = new byte[19]; gear[4] = 2;
        lifecycle.acceptAdditional(gear, ++time.now);
        check(Integer.valueOf(2).equals(session.getSignal("transmission.gear").getValue()), "initial gear");
        lifecycle.acceptRearView(1);
        check(session.getSignal("transmission.gear").getValue() == null, "reverse clears gear immediately");
        lifecycle.acceptAdditional(gear, ++time.now);
        check(session.getSignal("transmission.gear").getValue() == null, "reverse blocks gear receipts");
        lifecycle.acceptRearView(0);
        check(session.getSignal("transmission.gear").getValue() == null, "leaving reverse does not revive gear");
        lifecycle.acceptAdditional(gear, ++time.now);
        check(Integer.valueOf(2).equals(session.getSignal("transmission.gear").getValue()), "new gear after reverse");
        lifecycle.acceptHscan(selector(6), ++time.now);
        check(session.getSignal("transmission.gear").getValue() == null, "neutral clears previous gear");
        check("N".equals(session.getSignal("transmission.selector").getValue()), "neutral selector");
        lifecycle.acceptAdditional(gear, ++time.now);
        lifecycle.acceptHscan(selector(0), ++time.now);
        check(session.getSignal("transmission.gear").getValue() == null, "park clears previous gear");
        check("P".equals(session.getSignal("transmission.selector").getValue()), "park selector");
        lifecycle.acceptRearView(1);
        lifecycle.acceptIgnition(false, false);
        check(fake.removals == 3 && fake.listener == null, "ignition off unregisters");
        lifecycle.acceptAdditional(gear, ++time.now);
        check(session.getSignal("transmission.gear").getValue() == null, "ignition off rejects gear");
        lifecycle.acceptIgnition(true, false);
        lifecycle.acceptAdditional(gear, ++time.now);
        check(session.getSignal("transmission.gear").getValue() == null, "reverse retained across ignition");
        lifecycle.acceptRearView(0);
        check(session.getSignal("transmission.gear").getValue() == null, "clear does not restore gear");
        lifecycle.acceptAdditional(gear, ++time.now);
        check(Integer.valueOf(2).equals(session.getSignal("transmission.gear").getValue()), "new gear after ignition");
        lifecycle.tickDct();
        check(fake.requests == 4 && fake.registrations == 4, "ignition on restarts DCT");
        session.close();
        session.close();
        check(fake.removals == 4 && fake.listener == null, "session close unregisters exactly once");
        lifecycle.tickDct();
        check(fake.requests == 4 && fake.removals == 4, "closed session remains stopped");
        System.out.println("PASS JsApi lifecycle settings, session close, reverse and ignition");
        assumedSpeedUnit();
    }

    /** An assumed unit is visible to apps in the reading's detail until the vehicle sends the unit. */
    private static void assumedSpeedUnit() {
        Rig rig = new Rig(VehicleType.JS_KR, true, false);
        rig.lifecycle.acceptIgnition(true, false);
        rig.lifecycle.acceptMicom(42, ++rig.time.now);
        SignalReading<?> speed = rig.session.getSignal("vehicle.speed");
        check(speed.isAvailable() && Float.valueOf(42).equals(speed.getValue()) && speed.getErrorCode() == null
                && JsApi.DETAIL_UNIT_ASSUMED.equals(speed.getDetail()), "assumed unit detail");
        rig.lifecycle.acceptNMode("units", new byte[] {2, 0x2e, 0x52}, ++rig.time.now);
        SignalReading<?> known = rig.session.getSignal("vehicle.speed");
        check(Float.valueOf(42).equals(known.getValue()) && known.getDetail() == null
                && known.getReceivedAtMillis() == speed.getReceivedAtMillis(), "confirmed unit detail");
        rig.lifecycle.acceptMicom(43, ++rig.time.now);
        check(rig.session.getSignal("vehicle.speed").getDetail() == null, "known unit detail");
        rig.lifecycle.acceptIgnition(false, false);
        rig.lifecycle.acceptIgnition(true, false);
        check(rig.session.getSignal("vehicle.speed").getValue() == null, "ignition clears speed");
        rig.lifecycle.acceptMicom(44, ++rig.time.now);
        check(JsApi.DETAIL_UNIT_ASSUMED.equals(rig.session.getSignal("vehicle.speed").getDetail()), "assumed again");
        rig.lifecycle.acceptHscan(frame(0xc7, 1, 0, 0, 8, 0xb0, 0x81, 60, 0, 0, 30, 255, 255), ++rig.time.now);
        for (String id : new String[] {"electrical.battery_soc", "experimental.battery_current", "experimental.battery_temperature"}) {
            SignalReading<?> battery = rig.session.getSignal(id);
            check(battery.getValue() != null && JsApi.DETAIL_EXPERIMENTAL.equals(battery.getDetail()), id + " is marked experimental");
        }
        rig.session.close();
    }

    // ---- Frame trace recording ----

    private static byte[] frame(int... body) {
        byte[] result = new byte[264];
        int[] prefix = {255, 11, 142, 1, 139, 199, 1, 0};
        for (int i = 0; i < prefix.length; i++) result[i] = (byte) prefix[i];
        for (int i = 0; i < body.length; i++) result[8 + i] = (byte) body[i];
        for (int i = 0; i < 263; i++) result[263] ^= result[i];
        return result;
    }

    private static final class Rig {
        final Time time = new Time();
        final Fake fake = new Fake();
        final VehicleSession session;
        final JsApi.ReaderLifecycle lifecycle;
        final List<String> signals = new ArrayList<String>();
        long free = Long.MAX_VALUE;

        Rig(VehicleType type, boolean eligible, boolean dctSetting) {
            VehicleSession.Settings settings = VehicleSession.Settings.profileDefaults(false)
                    .withTransmissionType(VehicleSession.Settings.TransmissionType.DCT)
                    .withDctTemperatureEnabled(dctSetting);
            session = new VehicleSession(type, settings, time, false);
            session.setStatus(eligible ? VehicleSession.Mode.NORMAL : VehicleSession.Mode.LIMITED,
                    eligible ? null : "test limited");
            lifecycle = new JsApi.ReaderLifecycle(null, session, type, eligible, fake, time, false);
            session.attachLifecycle(lifecycle);
            for (String id : new String[] {"transmission.selector", "transmission.gear", "drive.mode", "engine.rpm",
                    "vehicle.speed", "experimental.fuel_economy", "transmission.type",
                    "transmission.dct_temperature.odd", "transmission.dct_temperature.even"}) {
                session.subscribeSignal(id, new VehicleSession.SignalListener() {
                    public void onSignal(SignalReading<?> r) {
                        signals.add(r.getSignalId() + "=" + r.getValue() + " " + r.getSourceId() + " " + r.getReceivedAtMillis());
                    }
                });
            }
        }
        TraceRecorder.Config config() {
            return new TraceRecorder.Config(new TraceRecorder.SpaceProbe() {
                public long usableBytes(File directory) { return free; }
            }).withResults(true);
        }
        TraceRecorder start(File directory, TraceRecorder.Config config) throws IOException {
            return JsApi.startTrace(session, directory, null, config);
        }
        void reply() {
            byte[] reply = new byte[36];
            reply[0] = 0x62; reply[1] = 1; reply[2] = (byte) 0xa4; reply[33] = 60; reply[35] = 70;
            fake.listener.onReply(reply);
        }
    }

    private static TraceReader.Trace read(File file) throws IOException {
        FileInputStream in = new FileInputStream(file);
        try { return TraceReader.read(in); }
        finally { in.close(); }
    }

    /** One compact line per input: path/id, plus the reason when gated. */
    private static List<String> inputs(TraceReader.Trace trace) {
        List<String> result = new ArrayList<String>();
        for (Map<String, Object> record : trace.records) if ("in".equals(record.get("rec")))
            result.add(record.get("path") + "/" + record.get("id")
                    + (record.get("reason") == null ? "" : ":" + record.get("reason")));
        return result;
    }

    private static String refusal(Rig rig, File directory) throws IOException {
        try { rig.start(directory, rig.config()); }
        catch (TraceRecorder.RefusedException e) { return e.getCode(); }
        return null;
    }

    private static void drive(Rig rig) {
        Time time = rig.time;
        JsApi.ReaderLifecycle life = rig.lifecycle;
        byte[] selector = selector(6);
        life.acceptHscan(java.util.Arrays.copyOfRange(selector, 100, 264), ++time.now);
        rig.reply();
        byte[] gear = new byte[19]; gear[4] = 2;
        life.acceptHscan(selector(0), ++time.now);
        life.acceptHscan(selector(5), ++time.now);
        life.acceptHscan(frame(0xc7, 1, 0, 4, 8, 0, 0, 0, 0, 0, 0x30), ++time.now);
        life.acceptNMode("units", new byte[] {0, 0, 0}, ++time.now);
        life.acceptMicom(42, ++time.now);
        life.acceptHscan(frame(0xc7, 1, 0, 0x22, 6, 50, 0), ++time.now);
        life.acceptNMode("rpm", new byte[] {(byte) 128, 0x3e, (byte) 0x80, (byte) 128, 83, 89, (byte) 204, (byte) 128}, ++time.now);
        life.acceptAdditional(gear, ++time.now);
        life.acceptRearView(1);
        life.acceptRearView(0);
        time.now += 4000; life.tickDct();
        time.now += 100; rig.reply();
        time.now += 4000; life.tickDct();
        time.now += 2600; life.tickDct();   // reply timeout, no new request yet
        time.now += 3600; life.tickDct();
        time.now += 100; rig.reply();
        life.disconnectHscan();
        life.acceptIgnition(false, false);
        life.acceptHscan(selector(0), ++time.now);
        time.now += 5000;
        life.acceptIgnition(true, false);
        life.acceptHscan(selector(7), ++time.now);
        life.tickDct();
        time.now += 100; rig.reply();
    }

    private static Rig prepared() {
        Rig rig = new Rig(VehicleType.JS_KR, true, true);
        rig.lifecycle.acceptIgnition(true, false);
        rig.lifecycle.tickDct();            // request sent before any trace
        rig.lifecycle.acceptHscan(java.util.Arrays.copyOfRange(selector(6), 0, 100), ++rig.time.now);
        rig.lifecycle.acceptRearView(0);
        return rig;
    }

    private static void recordAndReplay(File root) throws IOException {
        Rig plain = prepared();
        drive(plain);
        Rig traced = prepared();
        TraceRecorder recorder = traced.start(new File(root, "replay"), traced.config());
        drive(traced);
        recorder.marker("IDLE_P");
        try { recorder.marker("free text"); throw new AssertionError("free marker"); }
        catch (IllegalArgumentException expected) { }
        recorder.stop();
        check(plain.signals.equals(traced.signals) && plain.fake.requests == traced.fake.requests,
                "tracing changed behaviour " + plain.signals + " / " + traced.signals);
        TraceRecorder.Status status = recorder.status();
        check(status.isFinished() && !status.isFailed() && "USER_STOP".equals(status.getEndReason()), "stopped");
        TraceReader.Trace trace = read(status.getFile());
        TraceReplayer.Report report = TraceReplayer.replay(trace);
        check(trace.complete && report.matches() && report.count(TraceReplayer.Verdict.ORDER_DIFF) == 0
                && report.count(TraceReplayer.Verdict.MATCH) > 20 && report.count(TraceReplayer.Verdict.EXCLUDED) > 0,
                report.text());
        List<String> in = inputs(trace);
        int at = in.indexOf("nmode/units");
        check(at >= 0 && in.subList(at, at + 7).equals(java.util.Arrays.asList("nmode/units", "micom/speed",
                "hscan/chunk", "nmode/rpm", "nmode/additional", "oem/rear_view", "oem/rear_view")), "order " + in);
        for (String expected : new String[] {"oem/dct_reply:BEFORE_TRACE", "oem/dct_reply", "oem/dct_request",
                "ctl/tick", "ctl/dct_enabled", "ctl/transmission_query", "ctl/disconnect_hscan", "ctl/reset",
                "oem/ignition", "hscan/chunk:IGNITION_OFF"}) check(in.contains(expected), expected + " " + in);
        check(trace.records.toString().contains("transmission.dct_temperature.even"), "dct result");
    }

    /** The default trace holds inputs only, and the host computes the same results from it. */
    private static void inputsOnlyByDefault(File root) throws IOException {
        Rig plain = prepared();
        drive(plain);
        TraceReader.Trace[] traces = new TraceReader.Trace[2];
        long[] bytes = new long[2];
        for (int i = 0; i < 2; i++) {
            Rig rig = prepared();
            TraceRecorder.Config config = new TraceRecorder.Config(new TraceRecorder.SpaceProbe() {
                public long usableBytes(File directory) { return Long.MAX_VALUE; }
            });
            TraceRecorder recorder = rig.start(new File(root, "scope-" + i), i == 0 ? config : config.withResults(true));
            drive(rig);
            recorder.stop();
            check(plain.signals.equals(rig.signals), "tracing changed behaviour");
            traces[i] = read(recorder.status().getFile());
            bytes[i] = recorder.status().getBytes();
        }
        for (Map<String, Object> record : traces[0].records) check(!"out".equals(record.get("rec")), "result record " + record);
        check(inputs(traces[0]).equals(inputs(traces[1])) && bytes[0] < bytes[1], "same inputs, smaller file");
        check("inputs".equals(traces[0].header.get("capture.scope")) && "full".equals(traces[1].header.get("capture.scope")), "scope");
        TraceReplayer.Report report = TraceReplayer.replay(traces[0]);
        check(!report.isCompared() && !report.matches() && report.text().startsWith("NOT_COMPARED"), report.text());
        List<Object> small = values(TraceReplayer.results(traces[0])), full = values(TraceReplayer.results(traces[1]));
        check(small.size() > 20 && small.equals(full), "host results differ by scope");
    }
    private static List<Object> values(List<Map<String, Object>> results) {
        List<Object> all = new ArrayList<Object>();
        for (Map<String, Object> one : results) all.add(one.get("kind") + "/" + one.get("sig") + "=" + one.get("value") + "@" + one.get("t"));
        return all;
    }

    private static void gatedAndSettingOff(File root) throws IOException {
        Rig pd = new Rig(VehicleType.PD_KR, true, false);
        pd.lifecycle.acceptIgnition(true, false);
        TraceRecorder recorder = pd.start(new File(root, "pd"), pd.config());
        pd.lifecycle.acceptNMode("units", new byte[] {0, 0, 0}, ++pd.time.now);
        recorder.stop();
        check(inputs(read(recorder.status().getFile())).contains("nmode/units:PROFILE_SKIPPED"), "PD units");

        Rig limited = new Rig(VehicleType.JS_KR, false, true);
        recorder = limited.start(new File(root, "limited"), limited.config());
        limited.lifecycle.acceptHscan(selector(0), ++limited.time.now);
        limited.lifecycle.acceptRearView(1);
        limited.lifecycle.tickDct();
        recorder.stop();
        List<String> in = inputs(read(recorder.status().getFile()));
        check(in.equals(java.util.Arrays.asList("hscan/chunk:NOT_ELIGIBLE", "oem/rear_view:NOT_ELIGIBLE")), "limited " + in);

        Rig off = new Rig(VehicleType.JS_KR, true, false);
        off.lifecycle.acceptIgnition(true, false);
        recorder = off.start(new File(root, "dct-off"), off.config());
        for (int i = 0; i < 10; i++) { off.time.now += 4000; off.lifecycle.tickDct(); }
        recorder.stop();
        in = inputs(read(recorder.status().getFile()));
        check(off.fake.requests == 0 && off.fake.registrations == 0 && !in.contains("oem/dct_request")
                && !in.contains("ctl/dct_enabled"), "setting off " + in);
    }

    private static void limitsAndEnds(File root) throws IOException {
        Rig rig = new Rig(VehicleType.JS_KR, true, false);
        rig.lifecycle.acceptIgnition(true, false);
        File directory = new File(root, "limits");

        TraceRecorder recorder = rig.start(directory, rig.config().withMaxDurationMillis(1000));
        check("ALREADY_RUNNING".equals(refusal(rig, directory)), "second recording");
        rig.time.now += 1000;
        rig.lifecycle.acceptHscan(selector(0), rig.time.now);
        recorder.poll();
        check("TIME_LIMIT".equals(recorder.status().getEndReason()) && recorder.status().isFinished()
                && !inputs(read(recorder.status().getFile())).contains("hscan/chunk"), "time limit");

        recorder = rig.start(directory, rig.config().withMaxBytes(4000));
        for (int i = 0; i < 10; i++) rig.lifecycle.acceptHscan(selector(0), ++rig.time.now);
        recorder.poll();
        check("SIZE_LIMIT".equals(recorder.status().getEndReason()) && recorder.status().getDroppedEvents() > 0, "size limit");

        recorder = rig.start(directory, rig.config());
        rig.free = (32L << 20) * 2 - 1;
        recorder.poll();
        check("STORAGE_LOW".equals(recorder.status().getEndReason()), "running out of space");
        rig.free = (32L << 20) * 4 - 1;
        check("STORAGE_LOW".equals(refusal(rig, directory)), "start without space");
        rig.free = Long.MAX_VALUE;

        recorder = rig.start(directory, rig.config());
        rig.lifecycle.acceptIgnition(false, false);
        rig.time.now += 5000; recorder.poll();
        rig.lifecycle.acceptIgnition(true, false);
        rig.time.now += 20000; recorder.poll();
        check(recorder.status().getEndReason() == null, "ignition back within the grace period");
        rig.lifecycle.acceptIgnition(false, false);
        rig.time.now += 9999; recorder.poll();
        check(recorder.status().getEndReason() == null, "grace period");
        rig.time.now += 1; recorder.poll();
        check("IGNITION_OFF".equals(recorder.status().getEndReason()) && recorder.status().isFinished(), "ignition end");

        recorder = rig.start(directory, rig.config());
        recorder.stop();
        check("RETENTION_FULL".equals(refusal(rig, directory)), "sixth file");

        recorder = rig.start(new File(root, "closed"), rig.config());
        rig.session.close();
        check("SESSION_CLOSED".equals(recorder.status().getEndReason()) && recorder.status().isFinished()
                && read(recorder.status().getFile()).complete, "session close");
        check("SESSION_CLOSED".equals(refusal(rig, new File(root, "closed"))), "closed session");
    }

    private static void headerAndRecovery(File root) throws IOException {
        Rig rig = new Rig(VehicleType.JS_KR, true, false);
        rig.lifecycle.acceptIgnition(true, false);
        Map<String, Object> fields = new HashMap<String, Object>();
        fields.put("build.product", "js_kr");
        fields.put("build.serial", "SECRET-SERIAL");
        fields.put("android_id", "SECRET-ID");
        fields.put("profile", "PD_KR");
        fields.put("app.apk_sha256", "SECRET-not-a-hash");
        fields.put("vehicle_note.market", "SECRET place");
        File directory = new File(root, "recovery");
        TraceRecorder recorder = JsApi.startTrace(rig.session, directory, fields, rig.config());
        rig.lifecycle.acceptHscan(selector(0), ++rig.time.now);
        rig.lifecycle.acceptHscan(selector(5), ++rig.time.now);
        recorder.poll();
        check(TraceRecorder.recover(directory).isEmpty() && recorder.status().getFile().isFile(), "active file kept");

        // What a killed process leaves: the flushed lines and a cut one.
        File left = new File(root, "left");
        check(left.mkdirs(), "directory");
        File partial = new File(left, "trace-killed.jsonl.partial");
        FileInputStream in = new FileInputStream(recorder.status().getFile());
        FileOutputStream out = new FileOutputStream(partial);
        byte[] buffer = new byte[4096];
        for (int count; (count = in.read(buffer)) >= 0;) out.write(buffer, 0, count);
        out.write("{\"rec\":\"in\",\"se".getBytes("UTF-8"));
        in.close(); out.close();
        List<File> recovered = TraceRecorder.recover(left);
        check(recovered.size() == 1 && !partial.exists(), "recovered");
        TraceReader.Trace trace = read(recovered.get(0));
        check(!trace.complete && "RECOVERED".equals(trace.footer.get("end")) && TraceReplayer.replay(trace).matches()
                && inputs(trace).contains("hscan/chunk"), "recovered trace");
        check("js_kr".equals(trace.header.get("build.product")) && "JS_KR".equals(trace.header.get("profile")), "header");
        String text = trace.header.toString();
        check(!text.contains("SECRET") && !text.contains("serial") && !text.contains("android_id")
                && String.valueOf(trace.header.get("created_utc_date")).matches("\\d{4}-\\d\\d-\\d\\d"), text);
        recorder.stop();
    }

    /** A reply delivered on another thread during the request must not wait for inputLock. */
    private static void crossThreadReply(File root) throws IOException {
        Rig rig = new Rig(VehicleType.JS_KR, true, true);
        rig.lifecycle.acceptIgnition(true, false);
        TraceRecorder recorder = rig.start(new File(root, "cross-thread"), rig.config());
        byte[] reply = new byte[36];
        reply[0] = 0x62; reply[1] = 1; reply[2] = (byte) 0xa4; reply[33] = 60; reply[35] = 70;
        rig.fake.crossThreadReply = reply;
        rig.time.now += 4000;
        rig.lifecycle.tickDct();
        check(rig.fake.requests == 1 && rig.fake.replyFinished, "traced DCT request blocked a cross-thread reply");
        check(rig.session.getSignal("transmission.dct_temperature.odd").getValue() != null, "cross-thread reply applied");
        recorder.stop();
        TraceReader.Trace trace = read(recorder.status().getFile());
        List<String> in = inputs(trace);
        int request = in.indexOf("oem/dct_request"), answer = in.indexOf("oem/dct_reply");
        check(request >= 0 && answer > request, "request recorded before its reply " + in);
        check(TraceReplayer.replay(trace).matches(), TraceReplayer.replay(trace).text());
    }

    /** A refused DCT request is written as a dct conn line with a safe code, and replay still matches. */
    private static void dctFailureRecorded(File root) throws IOException {
        Rig rig = new Rig(VehicleType.JS_KR, true, true);
        rig.lifecycle.acceptIgnition(true, false);
        TraceRecorder recorder = rig.start(new File(root, "dct-failure"), rig.config());
        rig.fake.requestFailure = new SecurityException("not allowed");
        rig.time.now += 4000;
        rig.lifecycle.tickDct();
        check(rig.fake.requests == 1, "request attempted");
        SignalReading<?> dct = rig.session.getSignal("dct.connection");
        check(dct.getState() == SignalState.PERMISSION_DENIED && "PERMISSION_DENIED".equals(dct.getErrorCode()),
                "DCT refusal is readable outside a trace");
        recorder.stop();
        TraceReader.Trace trace = read(recorder.status().getFile());
        List<String> conn = new ArrayList<String>();
        for (Map<String, Object> record : trace.records) if ("conn".equals(record.get("rec")) && "dct".equals(record.get("path")))
            conn.add(record.get("state") + ":" + record.get("code"));
        check(conn.equals(java.util.Arrays.asList("connected:null", "failed:PERMISSION_DENIED")), "dct conn lines " + conn);
        check(!trace.records.toString().contains("not allowed"), "exception message kept out of the file");
        check(TraceReplayer.replay(trace).matches(), TraceReplayer.replay(trace).text());
    }

    /** close() returns while a request is still inside the service; isTerminated() waits for it and the unregistration. */
    private static void termination() {
        Time time = new Time();
        final java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        final int[] removals = {0};
        DctTransport slow = new DctTransport() {
            public void register(Listener listener) throws Exception {
                entered.countDown();
                while (release.getCount() > 0) try { release.await(); } catch (InterruptedException ignored) { }
            }
            public void request(byte[] header, byte[] payload) { throw new AssertionError("request after close"); }
            public void unregister() { removals[0]++; }
        };
        final VehicleSession session = new VehicleSession(VehicleType.JS_KR, VehicleSession.Settings.profileDefaults(false)
                .withTransmissionType(VehicleSession.Settings.TransmissionType.DCT).withDctTemperatureEnabled(true), time, false);
        session.setStatus(VehicleSession.Mode.NORMAL, null);
        JsApi.ReaderLifecycle lifecycle = new JsApi.ReaderLifecycle(new Context(), session, VehicleType.JS_KR,
                true, slow, time, true);
        session.attachLifecycle(lifecycle);
        lifecycle.acceptIgnition(true, false);
        try { check(entered.await(5, java.util.concurrent.TimeUnit.SECONDS), "DCT registration started"); }
        catch (InterruptedException e) { throw new AssertionError(e); }
        check(!session.isTerminated(), "terminated while open");
        session.close();
        await("other threads end", new Condition() { public boolean met() {
            return !alive("jsapi-hscan-reader") && !alive("jsapi-restriction-observer") && !alive("jsapi-pgs")
                    && !alive("jsapi-nmode-setup") && !alive("jsapi-micom-setup") && !alive("jsapi-ignition-setup")
                    && !alive("jsapi-phone-setup");
        } });
        check(!session.isTerminated() && removals[0] == 0, "terminated during a service call");
        release.countDown();
        await("termination", new Condition() { public boolean met() { return session.isTerminated(); } });
        check(removals[0] == 1, "late registration removed before termination " + removals[0]);
        System.out.println("PASS JsApi session termination");
    }

    private interface Condition { boolean met(); }
    private static void await(String message, Condition condition) {
        long until = System.nanoTime() + 5000000000L;
        while (!condition.met()) {
            check(System.nanoTime() < until, "timed out: " + message);
            try { Thread.sleep(2); } catch (InterruptedException ignored) { }
        }
    }
    private static JsApi.ReaderLifecycle oemLifecycle(VehicleSession session, Time time) {
        JsApi.ReaderLifecycle lifecycle = new JsApi.ReaderLifecycle(new Context(), session, VehicleType.JS_KR,
                true, new Fake(), time, false);
        lifecycle.retryMillis = 5;
        session.attachLifecycle(lifecycle);
        return lifecycle;
    }
    private static VehicleSession oemSession(Time time) {
        VehicleSession session = new VehicleSession(VehicleType.JS_KR, VehicleSession.Settings.profileDefaults(false), time, false);
        session.setStatus(VehicleSession.Mode.NORMAL, null);
        return session;
    }

    /** The PGS manager needs a Looper thread, both listeners are retried, and closing ends the threads. */
    private static void oemRegistration() {
        Time time = new Time();
        final VehicleSession session = oemSession(time);
        JsApi.ReaderLifecycle lifecycle = oemLifecycle(session, time);
        lifecycle.acceptIgnition(true, false);
        PgsManager.failures = 2; PgsManager.attempts = 0;
        lifecycle.startPgs();
        await("PGS connection", new Condition() { public boolean met() {
            return Boolean.TRUE.equals(session.getSignal("pgs.connection").getValue());
        } });
        check(PgsManager.attempts == 3, "PGS attempts " + PgsManager.attempts);
        check(session.getSignal("vehicle.rear_view").getState() == SignalState.NOT_RECEIVED, "no view reported yet");
        PgsManager.last.send(3);
        await("rear view on", new Condition() { public boolean met() {
            return Boolean.TRUE.equals(session.getSignal("vehicle.rear_view").getValue());
        } });
        SignalReading<?> view = session.getSignal("vehicle.rear_view");
        check(Integer.valueOf(3).equals(view.getRawValue()) && "pgs".equals(view.getSourceId()), "rear view raw");
        time.now += 3600000;
        lifecycle.acceptIgnition(false, false);
        lifecycle.acceptIgnition(true, false);
        check(Boolean.TRUE.equals(session.getSignal("vehicle.rear_view").getValue()), "rear view kept: only changes are reported");
        PgsManager.last.send(2);
        await("rear view off", new Condition() { public boolean met() {
            return Boolean.FALSE.equals(session.getSignal("vehicle.rear_view").getValue());
        } });

        NModeManager.failures = 2; NModeManager.attempts = 0; NModeManager.missingMethod = false;
        lifecycle.startNMode();
        await("N-mode connection", new Condition() { public boolean met() {
            return Boolean.TRUE.equals(session.getSignal("nmode.connection").getValue());
        } });
        check(NModeManager.attempts == 3 && NModeManager.registered, "N-mode attempts " + NModeManager.attempts);
        session.close();
        check(!NModeManager.registered && !PgsManager.last.registered(), "close unregisters");
        await("PGS thread end", new Condition() { public boolean met() { return !alive("jsapi-pgs"); } });

        // A missing method cannot appear later, so it is not tried again.
        final VehicleSession missing = oemSession(time);
        NModeManager.attempts = 0; NModeManager.missingMethod = true;
        oemLifecycle(missing, time).startNMode();
        await("N-mode ABI failure", new Condition() { public boolean met() {
            return "ABI_UNAVAILABLE".equals(missing.getSignal("nmode.connection").getErrorCode());
        } });
        await("N-mode thread end", new Condition() { public boolean met() { return !alive("jsapi-nmode-setup"); } });
        check(NModeManager.attempts == 1, "missing method retried");
        missing.close();
        NModeManager.missingMethod = false;

        // Closing during the wait ends the retry.
        VehicleSession waiting = oemSession(time);
        JsApi.ReaderLifecycle slow = oemLifecycle(waiting, time);
        slow.retryMillis = 60000;
        NModeManager.failures = 1; NModeManager.attempts = 0;
        slow.startNMode();
        await("first failure", new Condition() { public boolean met() { return NModeManager.attempts == 1; } });
        waiting.close();
        await("retry end", new Condition() { public boolean met() { return !alive("jsapi-nmode-setup"); } });
        check(NModeManager.attempts == 1, "retried after close");
        System.out.println("PASS JsApi OEM listener Looper, retry, rear view and close");
    }
    private static boolean phone(VehicleSession session, Object connected, Object battery, Object level, Object carrier) {
        Object[] expected = {connected, battery, level, carrier};
        String[] ids = {"phone.connected", "phone.battery_level", "phone.signal_level", "phone.carrier"};
        for (int i = 0; i < ids.length; i++) {
            SignalReading<?> reading = session.getSignal(ids[i]);
            Object value = reading.getValue();
            if (expected[i] == null ? value != null || reading.isAvailable() : !expected[i].equals(value)) return false;
        }
        return true;
    }

    /** Values change only by event, survive the ignition and never outlive the hands-free link. */
    private static void phoneStatus() {
        Time time = new Time();
        VehicleSession session = oemSession(time);
        JsApi.ReaderLifecycle lifecycle = oemLifecycle(session, time);
        check(phone(session, null, null, null, null), "phone unknown before any report");
        // Answers to the opening queries for a phone connected earlier.
        lifecycle.acceptPhoneBattery(4);
        lifecycle.acceptPhoneSignal(0, " SKT ");
        check(phone(session, true, 4, 0, "SKT"), "phone connected before the session");
        time.now += 3600000;
        lifecycle.acceptIgnition(true, false);
        lifecycle.acceptIgnition(false, false);
        check(phone(session, true, 4, 0, "SKT"), "phone kept over time and ignition");
        lifecycle.acceptPhoneBattery(6);
        lifecycle.acceptPhoneSignal(-1, "SKT");
        check(phone(session, true, null, null, null), "out of range levels refused");
        lifecycle.acceptPhoneBattery(5);
        lifecycle.acceptPhoneSignal(5, "");
        check(phone(session, true, 5, 5, null), "levels return, empty carrier is no value");
        lifecycle.acceptPhoneLink(3);
        check(phone(session, false, null, null, null), "disconnecting clears the phone");
        lifecycle.acceptPhoneLink(0);
        lifecycle.acceptPhoneBattery(0);
        lifecycle.acceptPhoneSignal(0, "SKT");
        check(phone(session, false, null, null, null), "late zero levels after disconnect ignored");
        lifecycle.acceptPhoneLink(1);
        lifecycle.acceptPhoneBattery(2);
        check(phone(session, false, 2, null, null), "levels accepted while connecting");
        lifecycle.acceptPhoneLink(2);
        check(phone(session, true, 2, null, null), "connected keeps the first levels");
        session.close();
        lifecycle.acceptPhoneBattery(1);

        VehicleSession none = oemSession(time);
        oemLifecycle(none, time).acceptPhoneBattery(-1);
        check(phone(none, false, null, null, null), "no phone at start");
        none.close();
        System.out.println("PASS JsApi phone status");
    }

    private static boolean alive(String name) {
        for (Thread thread : Thread.getAllStackTraces().keySet()) if (name.equals(thread.getName())) return true;
        return false;
    }

    private static void supportedList() {
        for (VehicleType type : VehicleType.values()) {
            java.util.Set<String> ids = JsApi.supportedSignals(type, true);
            check(ids.contains("vehicle.rear_view") && ids.contains("vehicle.ignition") && ids.contains("transmission.gear"), type + " common");
            check(!JsApi.supportedSignals(type, false).contains("vehicle.rear_view"), type + " limited");
            check(ids.contains("environment.ambient_temperature"), type + " ambient");
            check(ids.contains("transmission.dct_temperature.odd") == (type == VehicleType.JS_KR), type + " DCT");
            check(ids.contains("dct.connection") == (type == VehicleType.JS_KR), type + " DCT connection");
            check(ids.contains("phone.battery_level") == (type == VehicleType.JS_KR), type + " phone");
        }
    }

    /** @param args a new directory for trace files */
    public static void main(String[] args) throws IOException {
        File root = new File(args[0]);
        recordAndReplay(root);
        inputsOnlyByDefault(root);
        gatedAndSettingOff(root);
        limitsAndEnds(root);
        headerAndRecovery(root);
        crossThreadReply(root);
        dctFailureRecorded(root);
        oemRegistration();
        phoneStatus();
        termination();
        supportedList();
        System.out.println("PASS JsApi frame trace recording, limits, recovery and replay");
    }
}
