package org.jsapi.tester;

import android.app.Activity;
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
        setContentView(layout);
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

    @Override protected void onStop() {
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
        } catch (RuntimeException failure) {
            closeSession();
            status.setText("연결 실패 · " + failure.getClass().getSimpleName());
        }
    }

    private void closeSession() {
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
