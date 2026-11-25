package com.hkmc;

import android.content.Context;

/** Compile-only signatures observed in JS app calls. */
public class VehicleInfoManager {
    public static String BCM_SERVICE;
    public static VehicleInfoManager getInstance(Context context) {
        throw new UnsupportedOperationException("compile-only stub");
    }
    public Object getService(String name) {
        throw new UnsupportedOperationException("compile-only stub");
    }
}
