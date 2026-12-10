package org.jsapi.tester;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.StatFs;
import android.widget.ScrollView;
import java.io.File;
import java.io.FileInputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.zip.GZIPInputStream;
import org.jsapi.integration.trace.TraceRecorder;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.jsapi.core.SignalReading;
import org.jsapi.core.Subscription;
import org.jsapi.integration.plugin.JsApi;
import org.jsapi.plugin.VehicleSession;
import org.jsapi.plugin.VehicleType;

/** On-demand viewer for the common vehicle plugin. */
public final class PluginTestActivity extends Activity {
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private Spinner vehicle;
    private CheckBox capture;
    private TextView status;
    private TextView signal;
    private TextView exportResult;
    private Button export;
    private VehicleSession session;
    private TraceRecorder trace;
    private Button traceStart, traceStop, mark;
    private Spinner markers, transmission, market, nmode;
    private TextView traceStatus, traceNotice;
    private LinearLayout traceFiles;
    private boolean traceStarting, screenActive;
    private int generation;
    private final Handler traceHandler = new Handler();
    private static final String[] MARKER_CODES = {"IDLE_P", "GEAR_R", "GEAR_N", "GEAR_D", "STEADY_SPEED", "ACCEL", "BRAKE", "NMODE_ON", "NMODE_OFF", "OTHER"};
    private final Runnable traceTick = new Runnable() {
        public void run() {
            if (!screenActive) return;
            updateTrace();
            traceHandler.postDelayed(this, 1000);
        }
    };
    private Subscription statusSubscription;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        vehicle = new Spinner(this);
        vehicle.setContentDescription("차량");
        ArrayAdapter<VehicleType> adapter = new ArrayAdapter<VehicleType>(this,
                android.R.layout.simple_spinner_item, VehicleType.values());
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        vehicle.setAdapter(adapter);
        capture = new CheckBox(this);
        capture.setText("연결할 때 원시 데이터 수집");
        Button start = new Button(this);
        start.setText("선택한 차량으로 연결");
        Button refresh = new Button(this);
        refresh.setText("현재 신호 확인");
        export = new Button(this);
        export.setText("최신 원시 데이터 JSON 저장");
        export.setEnabled(false);
        status = new TextView(this);
        status.setText("정차 상태에서 차량을 선택해 연결하세요.");
        signal = new TextView(this);
        exportResult = new TextView(this);
        layout.addView(vehicle);
        layout.addView(capture);
        layout.addView(start);
        layout.addView(refresh);
        layout.addView(export);
        layout.addView(status);
        layout.addView(signal);
        layout.addView(exportResult);
        addTraceControls(layout);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);
        setContentView(scroll);
        start.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) { startSession(); }
        });
        refresh.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) { showCurrentSignal(); }
        });
        export.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) { saveRaw(); }
        });
    }

    @Override protected void onStart() {
        super.onStart();
        screenActive = true;
        traceHandler.post(traceTick);
        refreshTraceFiles(true);
    }

    @Override protected void onStop() {
        screenActive = false;
        generation++;
        traceHandler.removeCallbacks(traceTick);
        closeSession();
        super.onStop();
    }

    private void startSession() {
        closeSession();
        exportResult.setText("");
        try {
            VehicleType type = (VehicleType) vehicle.getSelectedItem();
            final VehicleSession opened = JsApi.open(this, type,
                    VehicleSession.Settings.profileDefaults(capture.isChecked()));
            session = opened;
            statusSubscription = opened.subscribeStatus(new VehicleSession.StatusListener() {
                public void onStatus(VehicleSession.Status update) {
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (session == opened) showCurrentSignal();
                        }
                    });
                }
            });
            export.setEnabled(opened.isRawEnabled());
            showCurrentSignal();
            updateTrace();
        } catch (RuntimeException failure) {
            closeSession();
            status.setText("연결 실패 · " + failure.getClass().getSimpleName());
        }
    }

    private void closeSession() {
        generation++;
        if (statusSubscription != null) {
            statusSubscription.close();
            statusSubscription = null;
        }
        if (session != null) {
            session.close();
            session = null;
        }
        export.setEnabled(false);
        signal.setText("");
        status.setText("연결 대기");
        if (traceStart != null) updateTrace();
    }


    private Spinner choices(LinearLayout parent, String label, String[] values) {
        TextView title = new TextView(this); title.setText(label); parent.addView(title);
        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, values);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter); parent.addView(spinner); return spinner;
    }

    private void addTraceControls(LinearLayout layout) {
        TextView safety = new TextView(this);
        safety.setText("정차 중이나 동승자만 조작하세요. 운전 중에는 조작하지 마세요."); layout.addView(safety);
        traceNotice = new TextView(this);
        traceNotice.setText("남기는 것: 차량 원본 바이트, 해석 결과, 기기 빌드 정보\n남기지 않는 것: 위치, 계정, 기기 일련번호, 블루투스, 미디어");
        layout.addView(traceNotice);
        transmission = choices(layout, "변속기 (선택)", new String[] {"UNKNOWN", "DCT", "MANUAL", "AT"});
        market = choices(layout, "시장 (선택)", new String[] {"선택 안 함", "KR", "OTHER"});
        nmode = choices(layout, "N모드 장착 (선택)", new String[] {"모름", "예", "아니오"});
        traceStart = new Button(this); traceStart.setText("추적 기록 시작"); layout.addView(traceStart);
        traceStop = new Button(this); traceStop.setText("추적 기록 중지"); layout.addView(traceStop);
        markers = choices(layout, "상황 표시", new String[] {"P 공회전", "R 기어", "N 기어", "D 기어", "일정 속도", "가속", "제동", "N모드 켬", "N모드 끔", "기타"});
        mark = new Button(this); mark.setText("상황 표시 남기기"); layout.addView(mark);
        traceStatus = new TextView(this); traceStatus.setText("추적 기록 대기"); layout.addView(traceStatus);
        TextView fileTitle = new TextView(this); fileTitle.setText("남은 기록 파일"); layout.addView(fileTitle);
        traceFiles = new LinearLayout(this); traceFiles.setOrientation(LinearLayout.VERTICAL); layout.addView(traceFiles);
        traceStart.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { startTrace(); } });
        traceStop.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (trace != null) trace.stop(); updateTrace(); } });
        mark.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            if (trace != null) trace.marker(MARKER_CODES[markers.getSelectedItemPosition()]);
        } });
        updateTrace();
    }

    private File traceDirectory() { return new File(getFilesDir(), "traces"); }

    private void startTrace() {
        final VehicleSession current = session;
        if (current == null || traceStarting || (trace != null && !trace.status().isFinished())) return;
        final int token = generation;
        final String trans = (String) transmission.getSelectedItem();
        final String selectedMarket = market.getSelectedItemPosition() == 0 ? null : (String) market.getSelectedItem();
        final Boolean selectedN = nmode.getSelectedItemPosition() == 0 ? null : Boolean.valueOf(nmode.getSelectedItemPosition() == 1);
        traceStarting = true; traceStatus.setText("기록 준비 중"); updateTrace();
        new Thread(new Runnable() { public void run() {
            TraceRecorder created = null; String error = null;
            try {
                java.util.Map<String, Object> fields = TraceHeaderCollector.collect(PluginTestActivity.this, trans, selectedMarket, selectedN);
                TraceRecorder.Config config = new TraceRecorder.Config(new TraceRecorder.SpaceProbe() {
                    public long usableBytes(File directory) {
                        StatFs fs = new StatFs(directory.getAbsolutePath());
                        return (long) fs.getAvailableBlocks() * (long) fs.getBlockSize();
                    }
                });
                created = JsApi.startTrace(current, traceDirectory(), fields, config);
            } catch (TraceRecorder.RefusedException e) { error = reason(e.getCode()); }
              catch (Exception e) { error = "기록 시작 실패 · " + e.getClass().getSimpleName(); }
            final TraceRecorder result = created; final String message = error;
            runOnUiThread(new Runnable() { public void run() {
                traceStarting = false;
                if (token != generation || !screenActive || session != current) {
                    if (result != null) result.stop();
                    updateTrace(); return;
                }
                trace = result;
                if (message != null) traceStatus.setText(message);
                updateTrace(); refreshTraceFiles(false);
            } });
        } }, "trace-start").start();
    }

    private static String reason(String code) {
        if (code == null) return "기록 중";
        if (code.equals("USER_STOP")) return "사용자가 중지함";
        if (code.equals("TIME_LIMIT")) return "시간 한도에 도달함";
        if (code.equals("SIZE_LIMIT")) return "크기 한도에 도달함";
        if (code.equals("STORAGE_LOW")) return "저장 공간 부족 또는 저장 실패";
        if (code.equals("IGNITION_OFF")) return "시동이 꺼짐";
        if (code.equals("SESSION_CLOSED")) return "화면 또는 연결이 종료됨";
        if (code.equals("RETENTION_FULL")) return "보관 한도에 도달했습니다. 오래된 파일을 삭제하세요.";
        if (code.equals("ALREADY_RUNNING")) return "이미 기록 중입니다";
        if (code.equals("RECOVERED")) return "중단된 기록을 복구함";
        return "기록 종료 · " + code;
    }

    private boolean wasFinished;
    private void updateTrace() {
        if (traceStart == null) return;
        TraceRecorder.Status state = trace == null ? null : trace.status();
        boolean recording = state != null && state.getEndReason() == null && !state.isFinished();
        traceStart.setEnabled(session != null && !traceStarting && (state == null || state.isFinished()));
        traceStop.setEnabled(recording); mark.setEnabled(recording); markers.setEnabled(recording);
        if (state != null) {
            traceStatus.setText((recording ? "기록 중" : reason(state.getEndReason())) + " · "
                    + (state.getElapsedMillis() / 1000) + "초 · " + state.getBytes() + "바이트 · 버린 건수 " + state.getDroppedEvents()
                    + (state.isFailed() ? " · 파일 저장 실패" : ""));
            if (state.isFinished() && !wasFinished && screenActive) refreshTraceFiles(false);
            wasFinished = state.isFinished();
        } else wasFinished = false;
        String notice = "남기는 것: 차량 원본 바이트, 해석 결과, 기기 빌드 정보\n남기지 않는 것: 위치, 계정, 기기 일련번호, 블루투스, 미디어";
        if (session != null && "LIMITED".equals(session.getStatus().getMode().name())) notice += "\n막힌 입력만 남습니다";
        traceNotice.setText(notice);
    }

    private void refreshTraceFiles(final boolean recover) {
        final int token = generation;
        new Thread(new Runnable() { public void run() {
            final ArrayList<File> files = new ArrayList<File>();
            final ArrayList<String> details = new ArrayList<String>();
            String failure = null;
            try {
                File dir = traceDirectory();
                if (recover) TraceRecorder.recover(dir);
                File[] list = dir.listFiles();
                if (list != null) for (File f : list) {
                    String name = f.getName();
                    if (!name.startsWith("trace-") || !(name.endsWith(".jsonl.gz") || name.endsWith(".jsonl.partial"))) continue;
                    files.add(f);
                    String detail = name + " · " + f.length() + "바이트 · " + (name.endsWith(".gz") ? "완료 파일" : "미완료");
                    if (name.endsWith(".gz")) {
                        try {
                            BufferedReader reader = new BufferedReader(new InputStreamReader(new GZIPInputStream(new FileInputStream(f)), "UTF-8"));
                            try {
                                String line, last = null; while ((line = reader.readLine()) != null) last = line;
                                if (last != null) { JSONObject footer = new JSONObject(last);
                                    String hash = footer.optString("sha256", "");
                                    detail = name + " · " + f.length() + "바이트 · " + (footer.optBoolean("complete", false) ? "완료" : "미완료")
                                            + (hash.length() >= 12 ? " · 내용 해시 " + hash.substring(0, 12) : ""); }
                            } finally { reader.close(); }
                        } catch (Exception ignored) { detail += " · 내용 확인 실패"; }
                    }
                    details.add(detail);
                }
            } catch (Exception e) { failure = "파일 확인 실패 · " + e.getClass().getSimpleName(); }
            final String error = failure;
            runOnUiThread(new Runnable() { public void run() {
                if (!screenActive || token != generation) return;
                traceFiles.removeAllViews();
                if (error != null) { TextView t = new TextView(PluginTestActivity.this); t.setText(error); traceFiles.addView(t); }
                for (int i = 0; i < files.size(); i++) {
                    final File file = files.get(i);
                    TextView label = new TextView(PluginTestActivity.this); label.setText(details.get(i)); traceFiles.addView(label);
                    Button delete = new Button(PluginTestActivity.this); delete.setText("이 파일 삭제"); traceFiles.addView(delete);
                    delete.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                        if (trace != null && !trace.status().isFinished() && file.equals(trace.status().getFile())) {
                            traceStatus.setText("기록 중인 파일은 삭제할 수 없습니다"); return;
                        }
                        new AlertDialog.Builder(PluginTestActivity.this).setMessage(file.getName() + " 파일을 삭제할까요?")
                            .setNegativeButton("취소", null).setPositiveButton("삭제", new DialogInterface.OnClickListener() {
                                public void onClick(DialogInterface dialog, int which) {
                                    if (trace != null && !trace.status().isFinished() && file.equals(trace.status().getFile())) {
                                        traceStatus.setText("기록 중인 파일은 삭제할 수 없습니다"); return;
                                    }
                                    new Thread(new Runnable() { public void run() {
                                        boolean ok = file.delete();
                                        if (!ok) runOnUiThread(new Runnable() { public void run() { traceStatus.setText("파일 삭제 실패"); } });
                                        refreshTraceFiles(false);
                                    } }, "trace-delete").start();
                                }
                            }).show();
                    } });
                }
            } });
        } }, "trace-files").start();
    }

    private void showCurrentSignal() {
        VehicleSession current = session;
        if (current == null) return;
        VehicleSession.Status state = current.getStatus();
        status.setText(current.getVehicleType().name() + " · " + state.getMode().name()
                + (state.getReason() == null ? "" : " · " + state.getReason()));
        SignalReading<?> speed = current.getSignal("vehicle.speed");
        signal.setText("vehicle.speed · " + speed.getState().name()
                + (speed.getValue() == null ? "" : " · " + speed.getValue()
                        + (speed.getUnit() == null ? "" : " " + speed.getUnit())));
    }

    private void saveRaw() {
        final VehicleSession current = session;
        if (current == null) return;
        final List<VehicleSession.RawSnapshot> samples = current.getRawSnapshot();
        final VehicleType type = current.getVehicleType();
        final VehicleSession.Status state = current.getStatus();
        exportResult.setText("원시 데이터를 저장 중입니다.");
        export.setEnabled(false);
        Thread writer = new Thread(new Runnable() {
            public void run() {
                String name = writeSnapshot(type, state, samples);
                final String message = name == null ? "원시 데이터 JSON 저장 실패"
                        : "저장 완료 · " + name + " · " + samples.size() + "건";
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (session != current) return;
                        exportResult.setText(message);
                        export.setEnabled(true);
                    }
                });
            }
        }, "js-api-raw-export");
        writer.start();
    }

    private String writeSnapshot(VehicleType type, VehicleSession.Status state,
            List<VehicleSession.RawSnapshot> samples) {
        String name = "js-api-raw-" + UUID.randomUUID().toString() + ".json";
        try {
            JSONObject result = new JSONObject();
            result.put("format", "js-api-raw-snapshot-v1");
            result.put("vehicle", type.name());
            JSONObject mode = new JSONObject();
            mode.put("mode", state.getMode().name());
            mode.put("reason", state.getReason() == null ? JSONObject.NULL : state.getReason());
            result.put("plugin_status", mode);
            JSONArray records = new JSONArray();
            for (VehicleSession.RawSnapshot sample : samples) {
                JSONObject record = new JSONObject();
                record.put("source_id", sample.getSource());
                record.put("kind", sample.getKind());
                record.put("received_at_elapsed_ms", sample.getTimestampMillis());
                record.put("raw_hex", hex(sample.getPayload()));
                records.put(record);
            }
            result.put("records", records);
            byte[] contents = result.toString(2).getBytes("UTF-8");
            FileOutputStream output = openFileOutput(name, MODE_PRIVATE);
            try {
                output.write(contents);
            } finally {
                output.close();
            }
            return name;
        } catch (IOException failure) {
            deleteFile(name);
            return null;
        } catch (JSONException failure) {
            return null;
        }
    }

    private static String hex(byte[] bytes) {
        char[] result = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 255;
            result[i * 2] = HEX[value >>> 4];
            result[i * 2 + 1] = HEX[value & 15];
        }
        return new String(result);
    }
}
