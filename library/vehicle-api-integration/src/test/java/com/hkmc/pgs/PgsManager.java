package com.hkmc.pgs;

import android.content.Context;
import android.os.Handler;

/** Like the HMD5 class, needs a Looper on the registering thread and delivers views there. */
public class PgsManager {
    public static volatile PgsManager last;
    /** Registrations that fail before one works. */
    public static volatile int failures;
    public static volatile int attempts;
    private volatile PgsStatusListener listener;
    private Handler handler;

    public PgsManager(Context context) { last = this; }
    public void registerPgsStatusListener(PgsStatusListener value) {
        attempts++;
        handler = new Handler();
        if (failures > 0) { failures--; throw new IllegalStateException("service not ready"); }
        listener = value;
    }
    public void unregisterPgsStatusListener(PgsStatusListener value) { listener = null; }
    public boolean registered() { return listener != null; }
    public void send(final int view) {
        handler.post(new Runnable() { public void run() {
            PgsStatusListener target = listener;
            if (target != null) target.onRVMViewStatusChanged(view);
        } });
    }
}
