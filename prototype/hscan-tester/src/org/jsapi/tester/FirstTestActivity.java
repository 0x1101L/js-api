package org.jsapi.tester;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.UUID;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SourceStatus;
import org.jsapi.integration.MediaBluetoothVehicleDataSource;
import org.jsapi.integration.ipc.VehicleApiClient;
import org.jsapi.tester.FirstTestEvidence.AudioReceiverRegistration;
import org.jsapi.tester.FirstTestEvidence.Comparison;
import org.jsapi.tester.FirstTestEvidence.PlaybackInterpretation;

/** Opt-in, foreground-only comparison and passive Bluetooth observation. */
public final class FirstTestActivity extends Activity {
    private final Handler handler = new Handler();
    private final Runnable expireSession = new Runnable() {
        public void run() {
            stopAudioObservation();
            clearOdometerDisplay();
            status.setText("5분 관찰이 끝났습니다. 결과를 저장하거나 취소하세요.");
            updateButtons();
        }
    };
    private final Runnable hideOdometer = new Runnable() {
        public void run() { clearOdometerDisplay(); }
    };

    private VehicleApiClient vehicleApi;
    private BroadcastReceiver audioReceiver;
    private FirstTestEvidence evidence;
    private long startedElapsed;
    private int stoppedAfterSeconds;
    private boolean reading;
    private boolean saving;
    private boolean resumed;
    private TextView status;
    private TextView odometer;
    private TextView audioStatus;
    private Button start;
    private Button read;
    private Button match;
    private Button mismatch;
    private Button notComparable;
    private Button save;
    private Button cancel;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.addView(text("정차 상태에서 시작하고 시험 화면을 열어 두세요."));
        start = button(panel, "시험 시작", new Runnable() {
            public void run() { startSession(); }
        });
        status = text("");
        panel.addView(status);
        audioStatus = text("");
        panel.addView(audioStatus);
        read = button(panel, "누적거리 조회", new Runnable() {
            public void run() { readOdometer(); }
        });
        odometer = text("");
        odometer.setSaveEnabled(false);
        panel.addView(odometer);
        LinearLayout comparisons = new LinearLayout(this);
        panel.addView(comparisons);
        match = compareButton(comparisons, "일치", Comparison.match);
        mismatch = compareButton(comparisons, "불일치", Comparison.mismatch);
        notComparable = compareButton(comparisons, "비교 불가", Comparison.not_comparable);
        save = button(panel, "시험 종료 및 결과 저장", new Runnable() {
            public void run() { saveSession(); }
        });
        cancel = button(panel, "시험 취소", new Runnable() {
            public void run() { discardSession("시험을 취소했습니다."); }
        });
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        setContentView(scroll);
        clearOdometerDisplay();
        bindApiService();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        updateButtons();
    }

    @Override protected void onPause() {
        resumed = false;
        clearOdometerDisplay();
        if (evidence != null && stoppedAfterSeconds < 0) {
            stopAudioObservation();
            status.setText("관찰이 끝났습니다. 결과를 저장하거나 취소하세요.");
        }
        super.onPause();
    }

    @Override protected void onStop() {
        if (evidence != null) discardSession("화면을 벗어나 시험을 종료했습니다.");
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (vehicleApi != null) vehicleApi.close();
        super.onDestroy();
    }

    private void bindApiService() {
        Intent service = new Intent();
        service.setComponent(new ComponentName(this, TesterApiService.class));
        try {
            vehicleApi = VehicleApiClient.bind(this, service,
                    new VehicleApiClient.ConnectionListener() {
                        public void onConnected(VehicleApiClient connected) { updateButtons(); }
                        public void onDisconnected(VehicleApiClient disconnected) {
                            clearOdometerDisplay();
                            status.setText("누적거리 조회 서비스 연결이 끊겼습니다.");
                            updateButtons();
                        }
                    });
        } catch (RuntimeException failure) {
            status.setText("누적거리 조회 서비스에 연결할 수 없습니다.");
        }
    }

    private void startSession() {
        long startedAtMillis = System.currentTimeMillis();
        startedElapsed = SystemClock.elapsedRealtime();
        stoppedAfterSeconds = -1;
        status.setText("계기판과 누적거리를 비교할 수 있습니다. "
                + "연결된 기기에서 Bluetooth 오디오를 재생하거나 일시정지해 보세요.");
        audioStatus.setText("Bluetooth 위젯 방송 대기 중 · 송신자 미인증");
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (this != audioReceiver || isInitialStickyBroadcast()) return;
                long elapsed = SystemClock.elapsedRealtime() - startedElapsed;
                PlaybackInterpretation interpretation = evidence.observeAudioBroadcast(intent, elapsed);
                if (interpretation != null) {
                    audioStatus.setText("Bluetooth 위젯 방송 도착 " + evidence.audioArrivalCount()
                            + "건 · 해석 " + audioLabel(interpretation) + " · 송신자 미인증");
                }
            }
        };
        AudioReceiverRegistration registration;
        try {
            registerReceiver(receiver, new IntentFilter(MediaBluetoothVehicleDataSource.AUDIO_WIDGET_ACTION));
            registration = AudioReceiverRegistration.registered;
        } catch (RuntimeException failure) {
            registration = AudioReceiverRegistration.registration_failed;
            audioStatus.setText("Bluetooth 방송 관찰을 시작하지 못했습니다.");
        }
        evidence = new FirstTestEvidence(startedAtMillis, registration);
        audioReceiver = registration == AudioReceiverRegistration.registered ? receiver : null;
        handler.postDelayed(expireSession, FirstTestEvidence.SESSION_SECONDS * 1000L);
        updateButtons();
    }

    private void readOdometer() {
        final FirstTestEvidence current = evidence;
        final VehicleApiClient client = vehicleApi;
        reading = true;
        clearOdometerDisplay();
        status.setText("누적거리 조회 중…");
        updateButtons();
        new Thread(new Runnable() {
            public void run() {
                SignalReading<?> sample = null;
                SourceStatus.State source = null;
                try {
                    // Starting the shared coordinator would query the full diagnostic catalog.
                    sample = client.readSignal(FirstTestEvidence.ODOMETER_SIGNAL);
                } catch (RuntimeException failure) {
                    // Report the fixed access state below.
                }
                try {
                    source = client.getSourceStatus(FirstTestEvidence.ODOMETER_SOURCE).getState();
                } catch (RuntimeException failure) {
                    // A disconnected service has no source status.
                }
                final SignalReading<?> result = sample;
                final SourceStatus.State sourceState = source;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (evidence != current) return;
                        reading = false;
                        Float value = current.observeOdometer(result, sourceState);
                        if (value != null && resumed && stoppedAfterSeconds < 0
                                && client.isConnected()) {
                            odometer.setText("조회값 " + value + " km (앱 표시 단위)\n"
                                    + "계기판의 누적거리와 단위를 함께 확인하세요.");
                            match.setEnabled(true);
                            mismatch.setEnabled(true);
                            handler.postDelayed(hideOdometer, 60_000L);
                            status.setText("계기판과 대조한 결과를 선택하세요.");
                        } else if (stoppedAfterSeconds < 0) {
                            status.setText("일시 표시할 수 있는 누적거리 조회값이 없습니다.");
                        }
                        updateButtons();
                    }
                });
            }
        }, "js-api-first-test-odometer").start();
    }

    private void saveSession() {
        if (stoppedAfterSeconds < 0) stopAudioObservation();
        clearOdometerDisplay();
        final FirstTestEvidence current = evidence;
        final String json = evidence.toJson(stoppedAfterSeconds);
        final String filename = "vehicle-api-first-test-" + UUID.randomUUID() + ".json";
        final File directory = getFilesDir();
        saving = true;
        status.setText("시험 결과 저장 중…");
        updateButtons();
        new Thread(new Runnable() {
            public void run() {
                final boolean saved = writeEvidence(directory, filename, json);
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (isDestroyed()) return;
                        saving = false;
                        if (saved && evidence == current) {
                            discardSession("첫 시험 결과 저장 · " + filename);
                        } else {
                            status.setText(saved ? "첫 시험 결과 저장 · " + filename
                                    : "첫 시험 결과를 저장하지 못했습니다.");
                        }
                        updateButtons();
                    }
                });
            }
        }, "js-api-first-test-save").start();
    }

    private static boolean writeEvidence(File directory, String filename, String json) {
        File staged = new File(directory, filename + ".pending");
        try {
            FileOutputStream output = new FileOutputStream(staged);
            try {
                output.write(json.getBytes("UTF-8"));
            } finally {
                output.close();
            }
            return staged.renameTo(new File(directory, filename));
        } catch (IOException failure) {
            return false;
        } finally {
            staged.delete();
        }
    }

    private void discardSession(String message) {
        if (stoppedAfterSeconds < 0) stopAudioObservation();
        evidence = null;
        reading = false;
        clearOdometerDisplay();
        audioStatus.setText("");
        status.setText(message);
        updateButtons();
    }

    private void stopAudioObservation() {
        handler.removeCallbacks(expireSession);
        stoppedAfterSeconds = (int) Math.min(FirstTestEvidence.SESSION_SECONDS,
                (SystemClock.elapsedRealtime() - startedElapsed) / 1000L);
        if (audioReceiver == null) return;
        BroadcastReceiver receiver = audioReceiver;
        audioReceiver = null;
        unregisterReceiver(receiver);
    }

    private void clearOdometerDisplay() {
        handler.removeCallbacks(hideOdometer);
        odometer.setText("");
        match.setEnabled(false);
        mismatch.setEnabled(false);
    }

    private void updateButtons() {
        boolean active = evidence != null;
        start.setEnabled(resumed && !active && !saving);
        read.setEnabled(active && resumed && !reading && stoppedAfterSeconds < 0
                && vehicleApi != null && vehicleApi.isConnected());
        notComparable.setEnabled(active && !reading && !saving);
        save.setEnabled(active && !reading && !saving);
        cancel.setEnabled(active && !saving);
    }

    private TextView text(String content) {
        TextView view = new TextView(this);
        view.setText(content);
        return view;
    }

    private Button button(LinearLayout panel, String label, final Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) { action.run(); }
        });
        panel.addView(button);
        return button;
    }

    private Button compareButton(LinearLayout panel, final String label, final Comparison result) {
        return button(panel, label, new Runnable() {
            public void run() {
                evidence.compare(result);
                clearOdometerDisplay();
                status.setText("선택한 비교 결과 · " + label);
            }
        });
    }

    private static String audioLabel(PlaybackInterpretation interpretation) {
        if (interpretation == PlaybackInterpretation.playing) return "재생";
        if (interpretation == PlaybackInterpretation.not_playing) return "비재생";
        if (interpretation == PlaybackInterpretation.widget_hidden) return "위젯 숨김";
        return "분류 안 됨";
    }
}
