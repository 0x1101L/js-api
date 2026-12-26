package org.jsapi.tester;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Collection;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SourceStatus;
import org.jsapi.integration.PrototypeVehicleApiFactory;
import org.jsapi.integration.ipc.VehicleApiClient;

/** User-triggered, read-only access check; values and raw payloads stay out of the dump. */
public final class MainActivity extends Activity {
    private static final String TAG = "JSAPI_VEHICLE_TEST";
    private VehicleApiClient vehicleApi;
    private TextView status;
    private Button scanButton;
    private Button saveButton;
    private volatile boolean scanning;
    private volatile boolean scanStarted;
    private String fieldRequest;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        scanButton = new Button(this);
        scanButton.setText("전체 차량 API 경로 진단 및 JSON 저장");
        saveButton = new Button(this);
        saveButton.setText("현재 상태 JSON 다시 저장");
        saveButton.setEnabled(false);
        Button firstTestButton = new Button(this);
        firstTestButton.setText("첫 실차 시험 · 누적거리 및 Bluetooth 오디오");
        Button pluginButton = new Button(this);
        pluginButton.setText("차량 플러그인 및 원시 데이터 점검");
        Button fieldButton = new Button(this);
        fieldButton.setText("현장 기록 시작 (주행 전에 켜 두기)");
        Button remoteStartButton = new Button(this);
        remoteStartButton.setText("원격시동 A등급 읽기 전용 확인(승인된 테스트만)");
        Button phoneStatusButton = new Button(this);
        phoneStatusButton.setText("휴대전화·배터리·스위치 상태 확인 (읽기 전용)");
        status = new TextView(this);
        status.setText("정차 상태에서 한 번 실행하세요. 값·raw payload는 저장하지 않습니다.\n"
                + "등록·조회 성공은 실차 값의 의미나 최신성을 증명하지 않습니다.\n");
        scanButton.setEnabled(false);
        layout.addView(scanButton);
        layout.addView(saveButton);
        layout.addView(firstTestButton);
        layout.addView(pluginButton);
        layout.addView(fieldButton);
        layout.addView(remoteStartButton);
        layout.addView(phoneStatusButton);
        layout.addView(status);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);
        setContentView(scroll);

        scanButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) { runScan(); }
        });
        saveButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) { saveLatest(); }
        });
        firstTestButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                if (!scanning) startActivity(new Intent(MainActivity.this, FirstTestActivity.class));
            }
        });
        pluginButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                if (!scanning) startActivity(new Intent(MainActivity.this, PluginTestActivity.class));
            }
        });
        fieldButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                if (!scanning) startActivity(new Intent(MainActivity.this, FieldSessionActivity.class));
            }
        });
        remoteStartButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                if (!scanning) startActivity(new Intent(MainActivity.this, RemoteStartATierActivity.class));
            }
        });
        phoneStatusButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                if (!scanning) startActivity(new Intent(MainActivity.this, PhoneStatusActivity.class));
            }
        });
        takeRequest(getIntent());
        bindApiService();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        takeRequest(intent);
        runRequest();
    }

    /** The field script asks for the same read-only scan or save as the buttons. */
    private void takeRequest(Intent intent) {
        String request = intent == null ? null : intent.getStringExtra("field");
        if ("scan".equals(request) || "save".equals(request)) fieldRequest = request;
    }

    private void runRequest() {
        if (fieldRequest == null || scanning || vehicleApi == null || !vehicleApi.isConnected()) return;
        String request = fieldRequest;
        fieldRequest = null;
        if ("save".equals(request) && scanStarted) saveLatest(); else runScan();
    }

    @Override protected void onDestroy() {
        if (vehicleApi != null) {
            vehicleApi.close();
            vehicleApi = null;
        }
        super.onDestroy();
    }

    private void bindApiService() {
        Intent service = new Intent();
        service.setComponent(new ComponentName("org.jsapi.tester",
                "org.jsapi.tester.TesterApiService"));
        try {
            vehicleApi = VehicleApiClient.bind(this, service,
                    new VehicleApiClient.ConnectionListener() {
                        public void onConnected(VehicleApiClient connected) {
                            scanButton.setEnabled(true);
                            status.setText("API 서비스에 연결됐습니다. 정차 상태에서 실행하세요.\n"
                                    + render());
                            runRequest();
                        }

                        public void onDisconnected(VehicleApiClient disconnected) {
                            scanButton.setEnabled(false);
                            saveButton.setEnabled(false);
                            status.setText("API 서비스 연결이 끊겼습니다.\n");
                        }
                    });
        } catch (RuntimeException failure) {
            vehicleApi = null;
            status.setText("API 서비스 바인딩 실패: "
                    + failure.getClass().getSimpleName() + "\n");
        }
    }

    private void runScan() {
        if (scanning) return;
        scanning = true;
        scanButton.setEnabled(false);
        status.setText("진단 중: 각 프로토타입을 순차 조회하고 비동기 경로 응답을 기다립니다.\n");
        Thread worker = new Thread(new Runnable() {
            public void run() {
                try {
                    vehicleApi.start();
                    scanStarted = true;
                    // Binder and socket callbacks are asynchronous; keep a bounded collection window.
                    Thread.sleep(2500L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (RuntimeException e) {
                    Log.e(TAG, "event=scan_start status=error type="
                            + e.getClass().getSimpleName());
                }
                String path = saveDump();
                final String result = path == null
                        ? "진단은 끝났지만 JSON 저장에 실패했습니다.\n"
                        : "진단 결과 저장: " + path + "\n";
                runOnUiThread(new Runnable() {
                    public void run() {
                        scanning = false;
                        scanButton.setEnabled(true);
                        saveButton.setEnabled(scanStarted);
                        status.setText(result + render());
                    }
                });
            }
        }, "js-api-tester-scan");
        worker.setDaemon(true);
        worker.start();
    }

    private void saveLatest() {
        if (scanning) return;
        scanning = true;
        saveButton.setEnabled(false);
        Thread worker = new Thread(new Runnable() {
            public void run() {
                String path = saveDump();
                final String result = path == null
                        ? "JSON 저장에 실패했습니다.\n" : "최신 상태 저장: " + path + "\n";
                runOnUiThread(new Runnable() {
                    public void run() {
                        scanning = false;
                        saveButton.setEnabled(scanStarted);
                        status.setText(result + render());
                    }
                });
            }
        }, "js-api-tester-save");
        worker.setDaemon(true);
        worker.start();
    }

    private String saveDump() {
        String json = buildJson();
        String name = "vehicle-api-diagnostic-" + System.currentTimeMillis() + ".json";
        FileOutputStream output = null;
        try {
            output = openFileOutput(name, MODE_PRIVATE);
            output.write(json.getBytes("UTF-8"));
            output.flush();
            Log.i(TAG, "event=dump_saved file=" + name + " value_fields=omitted raw_payloads=omitted");
            logRecords();
            return getFilesDir().getAbsolutePath() + "/" + name;
        } catch (IOException e) {
            Log.e(TAG, "event=dump_saved status=error type=" + e.getClass().getSimpleName());
            return null;
        } finally {
            if (output != null) {
                try { output.close(); } catch (IOException ignored) { }
            }
        }
    }

    private String buildJson() {
        StringBuilder out = new StringBuilder(4096);
        out.append("{\n  \"format\":\"js-api-vehicle-diagnostic-v1\",\n");
        out.append("  \"created_at_ms\":").append(System.currentTimeMillis()).append(",\n");
        out.append("  \"device_identity\":\"not independently verified\",\n");
        out.append("  \"value_policy\":\"signal values, provider rows, Binder strings, and socket bytes omitted\",\n");
        out.append("  \"source_statuses\":[");
        Collection<SourceStatus> sources = vehicleApi.getSourceStatuses();
        boolean first = true;
        for (SourceStatus source : sources) {
            if (!first) out.append(',');
            first = false;
            out.append("\n    {\"source_id\":\"").append(escape(source.getSourceId()))
                    .append("\",\"state\":\"").append(source.getState().name()).append("\"");
            appendOptional(out, "error_code", source.getErrorCode());
            out.append('}');
        }
        if (!first) out.append('\n').append("  ");
        out.append("],\n  \"signals\":[");
        Collection<String> signalIds = PrototypeVehicleApiFactory.diagnosticSignalIds();
        first = true;
        for (String signalId : signalIds) {
            SignalReading<?> reading = vehicleApi.getLatestSignal(signalId);
            if (!first) out.append(',');
            first = false;
            out.append("\n    {\"signal_id\":\"").append(escape(signalId))
                    .append("\",\"state\":\"").append(reading.getState().name())
                    .append("\",\"source_id\":\"").append(escape(reading.getSourceId()))
                    .append("\",\"received_at_ms\":").append(reading.getReceivedAtMillis());
            appendOptional(out, "unit", reading.getUnit());
            appendOptional(out, "error_code", reading.getErrorCode());
            Object value = reading.getValue();
            if (value != null) appendOptional(out, "value_type", value.getClass().getSimpleName());
            out.append('}');
        }
        if (!first) out.append('\n').append("  ");
        out.append("],\n  \"limits\":[\"registration does not prove callback delivery\",")
                .append("\"successful reads do not verify vehicle meaning or freshness\",")
                .append("\"broadcast sender is not authenticated\",")
                .append("\"hscan_mux bytes are not decoded or retained\",")
                .append("\"nmode decoder has no OEM event producer\"]\n}\n");
        return out.toString();
    }

    private String render() {
        StringBuilder out = new StringBuilder();
        out.append("\nSources\n");
        for (SourceStatus source : vehicleApi.getSourceStatuses()) {
            out.append("• ").append(source.getSourceId()).append(" : ")
                    .append(source.getState().name());
            if (source.getErrorCode() != null) out.append(" / ").append(source.getErrorCode());
            out.append('\n');
        }
        out.append("\nSignals (values omitted)\n");
        for (String signalId : PrototypeVehicleApiFactory.diagnosticSignalIds()) {
            SignalReading<?> reading = vehicleApi.getLatestSignal(signalId);
            out.append("• ").append(signalId).append(" : ").append(reading.getState().name());
            if (reading.getErrorCode() != null) out.append(" / ").append(reading.getErrorCode());
            out.append('\n');
        }
        return out.toString();
    }

    private void logRecords() {
        for (SourceStatus source : vehicleApi.getSourceStatuses()) {
            Log.i(TAG, "event=source source_id=" + source.getSourceId()
                    + " state=" + source.getState().name()
                    + " error=" + safe(source.getErrorCode()));
        }
        for (String signalId : PrototypeVehicleApiFactory.diagnosticSignalIds()) {
            SignalReading<?> reading = vehicleApi.getLatestSignal(signalId);
            Log.i(TAG, "event=signal signal_id=" + signalId + " state="
                    + reading.getState().name() + " error=" + safe(reading.getErrorCode())
                    + " value=omitted raw=omitted");
        }
    }

    private static void appendOptional(StringBuilder out, String key, String value) {
        if (value == null) return;
        out.append(",\"").append(key).append("\":\"").append(escape(value)).append('"');
    }

    private static String safe(String value) {
        return value == null ? "none" : value.replaceAll("[^A-Za-z0-9_.-]", "_");
    }

    private static String escape(String value) {
        StringBuilder out = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"') out.append("\\\"");
            else if (c == '\\') out.append("\\\\");
            else if (c == '\n') out.append("\\n");
            else if (c == '\r') out.append("\\r");
            else if (c == '\t') out.append("\\t");
            else if (c < 0x20) out.append('?');
            else out.append(c);
        }
        return out.toString();
    }
}
