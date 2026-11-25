package org.jsapi.broadcast;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

/** Observes one HSCAN diagnostic-completion broadcast; it never sends requests. */
public final class HscanDiagnosticBroadcastReader {
    public static final String ACTION_DIAGNOSTIC_NOTIFICATION =
            "com.hkmc.telematics.hscan.utils.intent.action.diag_noti";
    public static final String EXTRA_RESULT =
            "com.hkmc.telematics.hscan.utils.intent.extra.diag_result";
    public static final String EXTRA_TYPE =
            "com.hkmc.telematics.hscan.utils.intent.extra.done_diag_type";
    public static final String EXTRA_NOTIFICATION_ID =
            "com.hkmc.telematics.hscan.utils.intent.extra.done_diag_nid";

    public interface Callback {
        void onDiagnosticCompleted(DiagnosticResult result);
        void onMalformedBroadcast();
    }

    public static final class DiagnosticResult {
        public final int result;
        public final int type;
        public final int notificationId;

        private DiagnosticResult(int result, int type, int notificationId) {
            this.result = result;
            this.type = type;
            this.notificationId = notificationId;
        }
    }

    private final Context context;
    private final Callback callback;
    private boolean registered;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context receivedContext, Intent intent) {
            dispatch(intent);
        }
    };

    public HscanDiagnosticBroadcastReader(Context context, Callback callback)
            throws BroadcastReadException {
        if (context == null) {
            throw new BroadcastReadException(
                    BroadcastReadException.Reason.INVALID_CONTEXT, null);
        }
        if (callback == null) {
            throw new IllegalArgumentException("callback is required");
        }
        Context appContext = context.getApplicationContext();
        this.context = appContext == null ? context : appContext;
        this.callback = callback;
    }

    public synchronized void register() throws BroadcastReadException {
        if (registered) return;
        try {
            context.registerReceiver(receiver,
                    new IntentFilter(ACTION_DIAGNOSTIC_NOTIFICATION));
            registered = true;
        } catch (RuntimeException e) {
            throw new BroadcastReadException(
                    BroadcastReadException.Reason.REGISTER_FAILED, e);
        }
    }

    public synchronized void unregister() throws BroadcastReadException {
        if (!registered) return;
        try {
            context.unregisterReceiver(receiver);
            registered = false;
        } catch (RuntimeException e) {
            throw new BroadcastReadException(
                    BroadcastReadException.Reason.UNREGISTER_FAILED, e);
        }
    }

    private void dispatch(Intent intent) {
        Callback target;
        synchronized (this) {
            if (!registered) return;
            target = callback;
        }
        if (intent == null
                || !ACTION_DIAGNOSTIC_NOTIFICATION.equals(intent.getAction())) {
            return;
        }
        if (!intent.hasExtra(EXTRA_RESULT)
                || !intent.hasExtra(EXTRA_TYPE)
                || !intent.hasExtra(EXTRA_NOTIFICATION_ID)) {
            target.onMalformedBroadcast();
            return;
        }
        target.onDiagnosticCompleted(new DiagnosticResult(
                intent.getIntExtra(EXTRA_RESULT, 0),
                intent.getIntExtra(EXTRA_TYPE, 0),
                intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)));
    }
}
