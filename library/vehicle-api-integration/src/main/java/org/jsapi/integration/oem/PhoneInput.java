package org.jsapi.integration.oem;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;

/**
 * State of the phone connected over Bluetooth hands-free, from the broadcasts of the OEM Bluetooth app.
 * Sends only the two queries the OEM phone app also uses, which make the Bluetooth app repeat its last values.
 */
public final class PhoneInput {
    public interface Callback {
        /** @param state a BluetoothProfile state: 0 disconnected, 1 connecting, 2 connected, 3 disconnecting */
        void onLink(int state);
        /** @param level 0 to 5, or -1 when the Bluetooth app has no value */
        void onBattery(int level);
        /** @param strength 0 to 5, or -1 when the Bluetooth app has no value */
        void onSignal(int strength, String carrier);
    }

    private static final String BLUETOOTH = "android.permission.BLUETOOTH";
    private static final String HF = "com.broadcom.bt.hfdevice.profile.action.";
    static final String LINK = HF + "CONNECTION_STATE_CHANGED";
    static final String BATTERY = HF + "MOBIS_BT_BATTERY_LEVEL";
    static final String SIGNAL = HF + "MOBIS_BT_SIGNAL_STRENGTH";
    static final String QUERY_BATTERY = HF + "ACTION_MOBIS_REQUEST_BT_BATTERY_INFO";
    static final String QUERY_SIGNAL = HF + "ACTION_MOBIS_REQUEST_BT_CARRIER_INFO";
    static final String ADAPTER = "android.bluetooth.adapter.action.STATE_CHANGED";

    private final Context context;
    private final BroadcastReceiver receiver;
    private boolean closed, registered;
    private volatile boolean accepting;

    public PhoneInput(Context context, final Callback callback) {
        if (context == null || callback == null) throw new IllegalArgumentException("context and callback required");
        this.context = context;
        receiver = new BroadcastReceiver() {
            public void onReceive(Context ignored, Intent intent) {
                if (!accepting || intent == null) return;
                String action = intent.getAction();
                if (BATTERY.equals(action)) callback.onBattery(intent.getIntExtra("LEVEL", -1));
                else if (SIGNAL.equals(action)) {
                    callback.onSignal(intent.getIntExtra("STRENGTH", -1), intent.getStringExtra("CARRIER"));
                } else if (LINK.equals(action)) {
                    int state = intent.getIntExtra("android.bluetooth.profile.extra.STATE", -1);
                    if (state >= 0) callback.onLink(state);
                } else if (ADAPTER.equals(action)) {
                    int state = intent.getIntExtra("android.bluetooth.adapter.extra.STATE", -1);
                    // STATE_OFF or STATE_TURNING_OFF: no hands-free link can remain.
                    if (state == 10 || state == 13) callback.onLink(0);
                }
            }
        };
    }

    /** @throws SecurityException without BLUETOOTH, since a disconnected phone could then not be noticed */
    public synchronized void start() {
        if (closed) throw new IllegalStateException("phone input closed");
        if (registered) return;
        if (context.checkCallingOrSelfPermission(BLUETOOTH) != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("BLUETOOTH is required");
        }
        IntentFilter filter = new IntentFilter();
        filter.addAction(LINK);
        filter.addAction(BATTERY);
        filter.addAction(SIGNAL);
        filter.addAction(ADAPTER);
        context.registerReceiver(receiver, filter);
        registered = accepting = true;
        boolean success = false;
        try {
            // The broadcasts are not sticky, so a phone connected earlier is only seen by asking.
            context.sendBroadcast(new Intent(QUERY_BATTERY));
            context.sendBroadcast(new Intent(QUERY_SIGNAL));
            success = true;
        } finally { if (!success) remove(); }
    }

    public synchronized void close() { closed = true; remove(); }

    private void remove() {
        accepting = false;
        if (!registered) return;
        registered = false;
        context.unregisterReceiver(receiver);
    }
}
