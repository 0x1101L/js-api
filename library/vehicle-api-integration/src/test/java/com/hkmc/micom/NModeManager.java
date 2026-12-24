package com.hkmc.micom;

import android.content.Context;

/** Fails a set number of constructions, as the HMD5 class does while its service is missing. */
public class NModeManager {
    public static volatile int failures;
    public static volatile int attempts;
    public static volatile boolean registered;
    /** Set to refuse every registration with a missing method. */
    public static volatile boolean missingMethod;

    public NModeManager(Context context) {
        attempts++;
        if (failures > 0) { failures--; throw new IllegalArgumentException("service missing"); }
    }
    public void registerNModeListener(NModeListener listener) {
        if (missingMethod) throw new NoSuchMethodError("registerNModeListener");
        registered = true;
    }
    public void unregisterNModeListener(NModeListener listener) { registered = false; }
}
