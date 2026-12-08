package com.hkmc.telematics.hscan.tm_interface.milListener;

import android.os.Handler;
import android.os.Looper;

public abstract class HSMILListener {
    public static volatile boolean constructed;
    public static volatile boolean lastConstructedOnMainLooper;

    public HSMILListener() {
        Handler handler = new Handler();
        lastConstructedOnMainLooper = handler.getLooper() == Looper.getMainLooper();
        constructed = true;
    }

    public abstract void onNotiMILStatus(HSMILStatus status);
}
