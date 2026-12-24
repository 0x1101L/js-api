package org.jsapi.tester;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.StatFs;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;
import org.jsapi.core.SignalReading;
import org.jsapi.integration.plugin.JsApi;
import org.jsapi.integration.trace.TraceRecorder;
import org.jsapi.plugin.VehicleSession;
import org.jsapi.plugin.VehicleType;

/**
 * Hands-free recording for a parked field session: opens the JS session, keeps a trace running and
 * notes each step named by the host script. It only reads; DCT temperature requests stay off.
 */
public final class FieldSessionActivity extends Activity {
    static final String EXTRA_STEP = "step";
    private static final String TAG = "JSAPI_FIELD";
    private static final long MAX_FILE_BYTES = 16L << 20, TRACE_MILLIS = 15 * 60000L;
    private static final long[] TRACE_BYTES = {32L << 20, 8L << 20, 2L << 20};
    private final Handler handler = new Handler();
    private final Object fileLock = new Object();
    private TextView header, left, right;
    private VehicleSession session;
    private TraceRecorder trace;
    private List<String> ids = Collections.emptyList();
    private String step = "START", traceProblem;
    private boolean starting;
    private long lastState, lastSummary, nextTraceStart;
    private int generation;
    private File output;
    private final Runnable tick = new Runnable() {
        public void run() {
            if (session == null) return;
            update();
            handler.postDelayed(this, 500);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        header = text(16);
        panel.addView(header);
        LinearLayout columns = new LinearLayout(this);
        left = text(12);
        right = text(12);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        columns.addView(left, half);
        columns.addView(right, half);
        panel.addView(columns);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        setContentView(scroll);
        takeStep(getIntent());
    }

    private TextView text(int size) {
        TextView view = new TextView(this);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        return view;
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        takeStep(intent);
        if (session != null) mark();
    }

    private void takeStep(Intent intent) {
        String next = intent == null ? null : intent.getStringExtra(EXTRA_STEP);
        if (FieldRecord.validStep(next)) step = next;
    }

    @Override protected void onStart() {
        super.onStart();
        generation++;
        long now = SystemClock.elapsedRealtime();
        output = new File(new File(getFilesDir(), "field"), "field-" + now + ".jsonl");
        traceProblem = null;
        nextTraceStart = 0;
        lastState = lastSummary = 0;
        try {
            session = JsApi.open(this, VehicleType.JS_KR, VehicleSession.Settings.profileDefaults(true));
        } catch (RuntimeException failure) {
            openFailed(failure);
            return;
        } catch (LinkageError failure) {
            openFailed(failure);
            return;
        }
        ids = new ArrayList<String>(session.getSupportedSignals());
        Collections.sort(ids);
        mark();
        handler.post(tick);
    }

    private void openFailed(Throwable failure) {
        header.setText("js-api 열기 실패 · " + failure.getClass().getSimpleName());
        Log.e(TAG, "FIELD v=1 t=" + SystemClock.elapsedRealtime() + " step=" + step
                + " open=" + failure.getClass().getSimpleName());
    }

    @Override protected void onStop() {
        generation++;
        handler.removeCallbacks(tick);
        VehicleSession old = session;
        if (old != null) {
            record("close", readings());
            session = null;
            // Ends the trace with SESSION_CLOSED; its own thread finishes the file.
            old.close();
        }
        super.onStop();
    }

    private Map<String, SignalReading<?>> readings() { return session.getSignals(ids); }

    private void mark() {
        TraceRecorder current = trace;
        if (current != null) current.marker(FieldRecord.marker(step));
        Map<String, SignalReading<?>> now = readings();
        record("step", now);
        summarize(now);
    }

    private void update() {
        long now = SystemClock.elapsedRealtime();
        Map<String, SignalReading<?>> readings = readings();
        keepTracing(now);
        show(now, readings);
        if (now - lastState >= 5000) record("state", readings);
        if (now - lastSummary >= 5000) summarize(readings);
    }

    /** A trace ends at its limit or 10 s after ignition off; the next one starts by itself. */
    private void keepTracing(long now) {
        if (starting || now < nextTraceStart) return;
        if (trace != null) {
            TraceRecorder.Status status = trace.status();
            if (!status.isFinished()) return;
            if (status.isFailed()) traceProblem = "WRITE_FAILED";
            // Repeated off notices would otherwise fill the five-file limit with short traces.
            if ("IGNITION_OFF".equals(status.getEndReason())
                    && !Boolean.TRUE.equals(session.getSignal("vehicle.ignition").getValue())) return;
        }
        starting = true;
        final VehicleSession current = session;
        final int token = generation;
        new Thread(new Runnable() { public void run() {
            TraceRecorder started = null;
            String problem = null;
            try {
                Map<String, Object> fields = TraceHeaderCollector.collect(FieldSessionActivity.this, "UNKNOWN", "KR", null);
                for (long limit : TRACE_BYTES) {
                    try {
                        started = JsApi.startTrace(current, new File(getFilesDir(), "traces"), fields,
                                new TraceRecorder.Config(new TraceRecorder.SpaceProbe() {
                                    public long usableBytes(File directory) {
                                        StatFs fs = new StatFs(directory.getAbsolutePath());
                                        return (long) fs.getAvailableBlocks() * (long) fs.getBlockSize();
                                    }
                                }).withMaxDurationMillis(TRACE_MILLIS).withMaxBytes(limit));
                        problem = null;
                        break;
                    } catch (TraceRecorder.RefusedException refused) {
                        problem = refused.getCode();
                        // Only low storage can succeed with a smaller file.
                        if (!"STORAGE_LOW".equals(problem)) break;
                    }
                }
            } catch (Exception failure) { problem = failure.getClass().getSimpleName(); }
            catch (LinkageError failure) { problem = failure.getClass().getSimpleName(); }
            final TraceRecorder result = started;
            final String reason = problem;
            runOnUiThread(new Runnable() { public void run() {
                starting = false;
                if (token != generation) {
                    if (result != null) result.stop();
                    return;
                }
                nextTraceStart = SystemClock.elapsedRealtime() + 5000;
                traceProblem = reason;
                if (result != null) {
                    trace = result;
                    result.marker(FieldRecord.marker(step));
                }
            } });
        } }, "field-trace-start").start();
    }

    private String traceState() {
        if (traceProblem != null) return traceProblem;
        if (trace == null || starting) return "STARTING";
        String end = trace.status().getEndReason();
        return end == null ? "RECORDING" : end;
    }

    private void summarize(Map<String, SignalReading<?>> readings) {
        lastSummary = SystemClock.elapsedRealtime();
        TraceRecorder.Status status = trace == null ? null : trace.status();
        String[] files = new File(getFilesDir(), "traces").list();
        Log.i(TAG, FieldRecord.summary(lastSummary, step, traceState(), status == null ? 0 : status.getBytes(),
                status == null ? 0 : status.getDroppedEvents(), files == null ? 0 : files.length, ids, readings));
    }

    private void show(long now, Map<String, SignalReading<?>> readings) {
        StringBuilder top = new StringBuilder("현장 기록 · 단계 ").append(step).append(" · 추적 ").append(traceState())
                .append("\n운전 중에는 조작하지 마세요.  연결:");
        for (String link : FieldRecord.LINKS)
            top.append(' ').append(link).append('=').append(FieldRecord.link(readings.get(link + ".connection")));
        header.setText(top);
        List<String> shown = new ArrayList<String>();
        for (String id : ids) if (!id.endsWith(".connection")) shown.add(id);
        StringBuilder[] columns = {new StringBuilder(), new StringBuilder()};
        for (int i = 0; i < shown.size(); i++) {
            SignalReading<?> r = readings.get(shown.get(i));
            StringBuilder out = columns[i * 2 < shown.size() ? 0 : 1];
            out.append(shown.get(i)).append("  ");
            if (r.isAvailable()) {
                Object value = r.getValue();
                out.append(value instanceof Float ? String.format(java.util.Locale.US, "%.2f", value) : String.valueOf(value));
                if (r.getUnit() != null) out.append(' ').append(r.getUnit());
            } else out.append(r.getErrorCode() != null ? r.getErrorCode() : r.getState().name());
            out.append('\n');
        }
        left.setText(columns[0]);
        right.setText(columns[1]);
    }

    private void record(String kind, Map<String, SignalReading<?>> readings) {
        final long now = SystemClock.elapsedRealtime();
        lastState = now;
        final boolean periodic = "state".equals(kind);
        final File target = output;
        final JSONObject line;
        try { line = FieldRecord.state(kind, now, step, ids, readings).put("trace", traceState()); }
        catch (JSONException failure) { return; }
        new Thread(new Runnable() { public void run() {
            synchronized (fileLock) {
                if (periodic && target.length() > MAX_FILE_BYTES) return;
                try {
                    File directory = target.getParentFile();
                    if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("no directory");
                    FileOutputStream out = new FileOutputStream(target, true);
                    try { out.write((line.toString() + "\n").getBytes("UTF-8")); }
                    finally { out.close(); }
                } catch (IOException failure) { Log.e(TAG, "FIELD v=1 t=" + now + " file=WRITE_FAILED"); }
            }
        } }, "field-write").start();
    }
}
