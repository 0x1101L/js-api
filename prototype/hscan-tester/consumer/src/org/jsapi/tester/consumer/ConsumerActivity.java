package org.jsapi.tester.consumer;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Collection;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SourceStatus;
import org.jsapi.integration.ipc.VehicleApiClient;

/** Separate-package example consumer; displays status metadata without vehicle values. */
public final class ConsumerActivity extends Activity {
    private TextView status;
    private Button connectButton;
    private VehicleApiClient client;
    private boolean destroyed;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        connectButton = new Button(this);
        connectButton.setText("테스터 API 서비스에 연결하고 상태 조회");
        status = new TextView(this);
        status.setText("테스터 APK와 같은 키로 서명된 외부 앱 예제입니다.\n"
                + "연결 전에는 API를 호출하지 않습니다. 신호 값은 표시하지 않습니다.\n");
        ScrollView scroll = new ScrollView(this);
        scroll.addView(status);
        layout.addView(connectButton);
        layout.addView(scroll);
        setContentView(layout);
        connectButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) { bindToTester(); }
        });
    }

    @Override protected void onDestroy() {
        destroyed = true;
        VehicleApiClient current = client;
        client = null;
        if (current != null) current.close();
        super.onDestroy();
    }

    private void bindToTester() {
        if (client != null) return;
        connectButton.setEnabled(false);
        status.setText("테스터 서비스에 바인딩 중입니다.\n");
        Intent service = new Intent();
        service.setComponent(new ComponentName("org.jsapi.tester",
                "org.jsapi.tester.TesterApiService"));
        try {
            client = VehicleApiClient.bind(this, service,
                    new VehicleApiClient.ConnectionListener() {
                        public void onConnected(final VehicleApiClient connected) {
                            showResult("연결됨; 상태 조회 중입니다.\n");
                            Thread worker = new Thread(new Runnable() {
                                public void run() { readStatus(connected); }
                            }, "js-api-consumer-read");
                            worker.setDaemon(true);
                            worker.start();
                        }

                        public void onDisconnected(VehicleApiClient disconnected) {
                            if (client == disconnected) client = null;
                            disconnected.close();
                            showResult("서비스 연결이 끊겼습니다. 다시 연결할 수 있습니다.\n");
                        }
                    });
        } catch (RuntimeException failure) {
            client = null;
            connectButton.setEnabled(true);
            status.setText("바인딩 실패: " + failure.getClass().getSimpleName() + "\n"
                    + "테스터 APK 설치 여부와 서명 키가 같은지 확인하세요.\n");
        }
    }

    private void readStatus(VehicleApiClient connected) {
        String result;
        try {
            connected.start();
            Collection<SourceStatus> sources = connected.getSourceStatuses();
            SignalReading<?> speed = connected.readSignal("hscan.speed");
            StringBuilder out = new StringBuilder("서비스 연결 및 API 호출 성공\n")
                    .append("소스 상태 (값 미표시)\n");
            for (SourceStatus source : sources) {
                out.append("• ").append(source.getSourceId()).append(" : ")
                        .append(source.getState().name());
                if (source.getErrorCode() != null) {
                    out.append(" / ").append(source.getErrorCode());
                }
                out.append('\n');
            }
            out.append("\nhscan.speed 상태: ")
                    .append(speed == null ? "응답 없음" : speed.getState().name());
            if (speed != null && speed.getErrorCode() != null) {
                out.append(" / ").append(speed.getErrorCode());
            }
            out.append("\n성공은 실차 값의 의미나 최신성을 증명하지 않습니다.\n");
            result = out.toString();
        } catch (RuntimeException failure) {
            result = "API 조회 실패: " + failure.getClass().getSimpleName() + "\n";
        }
        showResult(result);
    }

    private void showResult(final String text) {
        runOnUiThread(new Runnable() {
            public void run() {
                if (destroyed) return;
                status.setText(text);
                connectButton.setEnabled(client == null);
            }
        });
    }
}
