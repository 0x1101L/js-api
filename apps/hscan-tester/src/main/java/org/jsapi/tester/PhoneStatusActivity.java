package org.jsapi.tester;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.BufferedReader;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Map;
import org.jsapi.core.SignalReading;
import org.jsapi.integration.plugin.JsApi;
import org.jsapi.plugin.VehicleSession;
import org.jsapi.plugin.VehicleType;

/** Shows phone, battery and switch readings while in front. Values stay on screen; the file is status-only. */
public final class PhoneStatusActivity extends Activity {
    private final Handler handler = new Handler();
    private final Runnable tick = new Runnable() {
        public void run() {
            show();
            handler.postDelayed(this, 1000);
        }
    };
    private VehicleSession session;
    private TextView connection, values, result;
    private Button save;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        TextView notice = new TextView(this);
        notice.setText("읽기 전용입니다. 정차 상태에서 확인하세요. 값은 화면에만 표시하고 저장하지 않습니다.");
        save = new Button(this);
        save.setText("상태만 JSON 저장");
        result = new TextView(this);
        connection = new TextView(this);
        values = new TextView(this);
        values.setTextSize(18);
        layout.addView(notice);
        layout.addView(save);
        layout.addView(result);
        layout.addView(connection);
        layout.addView(values);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);
        setContentView(scroll);
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) { save(); }
        });
    }

    @Override protected void onStart() {
        super.onStart();
        values.setText("");
        try {
            // Default settings: no raw capture and no DCT temperature requests.
            session = JsApi.open(this, VehicleType.JS_KR, VehicleSession.Settings.profileDefaults(false));
            handler.post(tick);
        } catch (RuntimeException failure) {
            connection.setText("연결 실패 · " + failure.getClass().getSimpleName());
        }
        save.setEnabled(session != null);
    }

    @Override protected void onStop() {
        handler.removeCallbacks(tick);
        if (session != null) {
            session.close();
            session = null;
        }
        save.setEnabled(false);
        super.onStop();
    }

    private void show() {
        if (session == null) return;
        VehicleSession.Status status = session.getStatus();
        connection.setText(status.getMode() == VehicleSession.Mode.NORMAL ? "차량 연결: 정상"
                : "차량 연결: 제한됨 · " + status.getReason());
        values.setText(PhoneStatusRecord.screen(session.getSignals(PhoneStatusRecord.ids()),
                SystemClock.elapsedRealtime(), System.currentTimeMillis()));
    }

    private void save() {
        if (session == null) return;
        Map<String, SignalReading<?>> readings = session.getSignals(PhoneStatusRecord.ids());
        String json = PhoneStatusRecord.json(readings, SystemClock.elapsedRealtime(),
                session.getStatus().getMode().name(), commit());
        String name = "phone-status-" + System.currentTimeMillis() + ".json";
        try {
            FileOutputStream output = openFileOutput(name, MODE_PRIVATE);
            try { output.write(json.getBytes("UTF-8")); } finally { output.close(); }
            result.setText("저장 완료: " + name);
        } catch (IOException failure) {
            result.setText("저장 실패 · " + failure.getClass().getSimpleName());
        }
    }

    private String commit() {
        try {
            BufferedReader reader = new BufferedReader(new InputStreamReader(getAssets().open("trace-commit.txt"), "UTF-8"));
            try { return reader.readLine(); } finally { reader.close(); }
        } catch (IOException missing) { return null; }
    }
}
