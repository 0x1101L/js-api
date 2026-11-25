package org.jsapi.broadcast;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;

/** Explicitly observes an engine-idle broadcast candidate; never sends broadcasts. */
public final class EngineIdleBroadcastReader {
    public static final String ACTION = "com.hkmc.intent.action.ENGINE_IDLE";
    public static final String EXTRA_COUNT = "notiCount";

    public interface Callback {
        void onEngineIdleNotification(int count);
        void onMalformedBroadcast();
    }

    private final Context context;
    private final Callback callback;
    private boolean registered;
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            dispatch(intent);
        }
    };

    public EngineIdleBroadcastReader(Context context, Callback callback)
            throws BroadcastReadException {
        if (context == null) throw new BroadcastReadException(
                BroadcastReadException.Reason.INVALID_CONTEXT, null);
        if (callback == null) throw new IllegalArgumentException("callback is required");
        Context appContext = context.getApplicationContext();
        this.context = appContext == null ? context : appContext;
        this.callback = callback;
    }

    public synchronized void register() throws BroadcastReadException {
        if (registered) return;
        try {
            context.registerReceiver(receiver, new IntentFilter(ACTION));
            registered = true;
        } catch (RuntimeException e) {
            throw new BroadcastReadException(BroadcastReadException.Reason.REGISTER_FAILED, e);
        }
    }

    public synchronized void unregister() throws BroadcastReadException {
        if (!registered) return;
        try {
            context.unregisterReceiver(receiver);
            registered = false;
        } catch (RuntimeException e) {
            throw new BroadcastReadException(BroadcastReadException.Reason.UNREGISTER_FAILED, e);
        }
    }

    private void dispatch(Intent intent) {
        synchronized (this) {
            if (!registered) return;
        }
        if (intent == null || !ACTION.equals(intent.getAction())) return;
        Object count;
        try {
            Bundle extras = intent.getExtras();
            count = extras == null ? null : extras.get(EXTRA_COUNT);
        } catch (RuntimeException e) {
            callback.onMalformedBroadcast();
            return;
        }
        if (!(count instanceof Integer)) {
            callback.onMalformedBroadcast();
            return;
        }
        callback.onEngineIdleNotification(((Integer) count).intValue());
    }
}
