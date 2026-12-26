package org.jsapi.tester;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * A-tier (and optional B-tier) read-only Binder probe screen for the three MICOM
 * services named in the remote-start field plan (com.hkmc.micom.bcm/tmu/power).
 *
 * This screen never calls a D-grade (engine/power/reset) transaction code; its
 * whitelist lives in {@link RemoteStartATierWhitelist} as fixed source constants.
 * Every Binder call runs on a worker thread with a timeout; nothing runs on the UI
 * thread. Results are status-only: method name, txn number, classification, and a raw
 * numeric/boolean value or exception class name -- never VIN, GPS, phone number,
 * address, full log text, a key, or a token.
 */
public final class RemoteStartATierActivity extends Activity {
    private TextView status;
    private Button runA;
    private Button runB;
    private Button save;
    private volatile boolean running;
    private RemoteStartATierProbe probe;
    private final List<RemoteStartATierResult> lastAResults = new ArrayList<RemoteStartATierResult>();
    private final List<RemoteStartATierResult> lastBResults = new ArrayList<RemoteStartATierResult>();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        probe = new RemoteStartATierProbe();

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        TextView banner = new TextView(this);
        banner.setText("A등급 읽기 전용 확인입니다. 실차 상태를 바꾸는 호출은 이 화면에 없습니다.\n"
                + "D등급(엔진·전원·리셋) 번호는 이 앱 어디에도 포함되어 있지 않습니다.\n"
                + "주차 상태에서 한 번 실행하세요. VIN·위치·전화번호·키는 기록하지 않습니다.\n");
        runA = new Button(this);
        runA.setText("A등급 읽기 진단 실행 (3개 서비스)");
        runB = new Button(this);
        runB.setText("B등급 리스너 등록/해제(선택, 약 10초)");
        save = new Button(this);
        save.setText("결과 JSON 저장");
        save.setEnabled(false);
        status = new TextView(this);
        status.setText("실행 전\n");
        layout.addView(banner);
        layout.addView(runA);
        layout.addView(runB);
        layout.addView(save);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(status);
        layout.addView(scroll);
        setContentView(layout);

        runA.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) { runARead(); }
        });
        runB.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) { runBListeners(); }
        });
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) { saveResults(); }
        });
    }

    @Override protected void onDestroy() {
        if (probe != null) probe.shutdown();
        super.onDestroy();
    }

    private void setRunning(boolean value) {
        running = value;
        runA.setEnabled(!value);
        runB.setEnabled(!value);
    }

    private void runARead() {
        if (running) return;
        setRunning(true);
        status.setText("A등급 진단 중: 세 서비스를 차례로 조회합니다.\n");
        Thread worker = new Thread(new Runnable() {
            public void run() {
                final List<RemoteStartATierResult> results = new ArrayList<RemoteStartATierResult>();
                RemoteStartATierService[] services = RemoteStartATierService.values();
                List<RemoteStartATierItem> items = RemoteStartATierWhitelist.aGradeReads();
                for (int s = 0; s < services.length; s++) {
                    RemoteStartATierService service = services[s];
                    RemoteStartATierProbe.ResolvedService resolved = probe.resolve(service);
                    results.add(resolved.descriptorResult);
                    if (resolved.binder == null) continue;
                    for (int i = 0; i < items.size(); i++) {
                        RemoteStartATierItem item = items.get(i);
                        if (item.service != service) continue;
                        results.add(probe.probeRead(resolved.binder, item));
                    }
                }
                runOnUiThread(new Runnable() {
                    public void run() {
                        lastAResults.clear();
                        lastAResults.addAll(results);
                        setRunning(false);
                        save.setEnabled(true);
                        status.setText(renderResults("A등급 결과", results)
                                + "\n" + RemoteStartASafetyChecklist.build(results));
                    }
                });
            }
        }, "js-api-remote-start-a-tier");
        worker.setDaemon(true);
        worker.start();
    }

    private void runBListeners() {
        if (running) return;
        setRunning(true);
        status.setText("B등급 리스너 등록 중: 등록 후 약 10초 콜백을 기다립니다.\n"
                + "BCM 콜백은 메서드 이름과 값으로 해독합니다. TMU·전원 콜백은 번호로만 기록합니다.\n");
        Thread worker = new Thread(new Runnable() {
            public void run() {
                final List<RemoteStartATierResult> results = new ArrayList<RemoteStartATierResult>();
                RemoteStartATierService[] services = RemoteStartATierService.values();
                List<RemoteStartATierItem> items = RemoteStartATierWhitelist.bGradeListeners();
                for (int s = 0; s < services.length; s++) {
                    RemoteStartATierService service = services[s];
                    RemoteStartATierProbe.ResolvedService resolved = probe.resolve(service);
                    if (resolved.binder == null) {
                        results.add(resolved.descriptorResult);
                        continue;
                    }
                    RemoteStartATierItem registerItem = find(items, service, true);
                    RemoteStartATierItem unregisterItem = find(items, service, false);
                    if (registerItem == null || unregisterItem == null) continue;
                    boolean isBcm = service == RemoteStartATierService.BCM;
                    RemoteStartATierProbe.CallbackSink sink =
                            new RemoteStartATierProbe.CallbackSink(service.binderName, isBcm);
                    RemoteStartATierResult registerResult = probe.registerListener(resolved.binder, service,
                            registerItem.txn, registerItem.methodName, sink);
                    results.add(registerResult);
                    if (registerResult.classification == RemoteStartATierResult.Classification.OK) {
                        if (isBcm) {
                            // Read-only: provoke the IBCMListener callbacks by calling the 9 void
                            // BCM getters while the listener is registered, so each delivering
                            // callback carries the value its getter could not return directly.
                            provokeBcmVoidGetters(resolved.binder, results);
                        }
                        try {
                            Thread.sleep(RemoteStartATierProbe.CALLBACK_WAIT_MS);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                        List<RemoteStartATierResult> received = sink.drain();
                        if (received.isEmpty()) {
                            results.add(RemoteStartATierResult.callbackTimeout(
                                    service.binderName, registerItem.methodName, registerItem.txn));
                        } else {
                            results.addAll(received);
                        }
                        results.add(probe.registerListener(resolved.binder, service,
                                unregisterItem.txn, unregisterItem.methodName, sink));
                    }
                }
                runOnUiThread(new Runnable() {
                    public void run() {
                        lastBResults.clear();
                        lastBResults.addAll(results);
                        setRunning(false);
                        save.setEnabled(true);
                        status.setText(renderResults("B등급 결과", results));
                    }
                });
            }
        }, "js-api-remote-start-b-tier");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Calls the 9 void-returning BCM getters (read-only, already in the A-grade
     * whitelist) one by one while the BCM listener is registered, with a short pause
     * between each, so the matching IBCMListener callback fires and carries the status
     * value the getter itself returns void. Each getter call is recorded too, so its
     * {@code void} return and the decoded callback that follows can be read together.
     */
    private void provokeBcmVoidGetters(android.os.IBinder bcmBinder, List<RemoteStartATierResult> results) {
        List<RemoteStartATierItem> reads = RemoteStartATierWhitelist.aGradeReads();
        for (int i = 0; i < reads.size(); i++) {
            RemoteStartATierItem item = reads.get(i);
            if (item.service != RemoteStartATierService.BCM) continue;
            if (item.returnKind != RemoteStartATierItem.ReturnKind.VOID) continue;
            results.add(probe.probeRead(bcmBinder, item));
            try {
                Thread.sleep(300L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static RemoteStartATierItem find(List<RemoteStartATierItem> items,
            RemoteStartATierService service, boolean register) {
        for (int i = 0; i < items.size(); i++) {
            RemoteStartATierItem item = items.get(i);
            if (item.service != service) continue;
            boolean isRegister = item.methodName.startsWith("register");
            if (isRegister == register) return item;
        }
        return null;
    }

    private static String renderResults(String title, List<RemoteStartATierResult> results) {
        StringBuilder out = new StringBuilder();
        out.append(title).append('\n');
        for (int i = 0; i < results.size(); i++) {
            out.append("• ").append(results.get(i).toLine()).append('\n');
        }
        return out.toString();
    }

    private void saveResults() {
        if (running) return;
        final List<RemoteStartATierResult> a = new ArrayList<RemoteStartATierResult>(lastAResults);
        final List<RemoteStartATierResult> b = new ArrayList<RemoteStartATierResult>(lastBResults);
        Thread worker = new Thread(new Runnable() {
            public void run() {
                final String path = writeDump(a, b);
                runOnUiThread(new Runnable() {
                    public void run() {
                        status.setText((path == null ? "JSON 저장 실패\n" : "저장 완료: " + path + "\n")
                                + status.getText());
                    }
                });
            }
        }, "js-api-remote-start-save");
        worker.start();
    }

    private String writeDump(List<RemoteStartATierResult> a, List<RemoteStartATierResult> b) {
        StringBuilder json = new StringBuilder(2048);
        json.append("{\n  \"format\":\"js-api-remote-start-a-tier-v1\",\n")
                .append("  \"value_policy\":\"status-only: method, txn, classification, raw numeric/boolean value or exception class, descriptor\",\n")
                .append("  \"a_grade\":[");
        appendResults(json, a);
        json.append("],\n  \"b_grade\":[");
        appendResults(json, b);
        json.append("]\n}\n");
        String name = "remote-start-a-tier-" + System.currentTimeMillis() + ".json";
        FileOutputStream output = null;
        try {
            output = openFileOutput(name, MODE_PRIVATE);
            output.write(json.toString().getBytes("UTF-8"));
            output.flush();
            return getFilesDir().getAbsolutePath() + "/" + name;
        } catch (IOException failure) {
            return null;
        } finally {
            if (output != null) {
                try { output.close(); } catch (IOException ignored) { }
            }
        }
    }

    private static void appendResults(StringBuilder out, List<RemoteStartATierResult> results) {
        for (int i = 0; i < results.size(); i++) {
            if (i > 0) out.append(',');
            out.append('\n').append("    ").append(results.get(i).toJsonFragment());
        }
        if (!results.isEmpty()) out.append('\n').append("  ");
    }
}
