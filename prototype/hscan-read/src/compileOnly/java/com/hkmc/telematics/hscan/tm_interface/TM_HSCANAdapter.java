package com.hkmc.telematics.hscan.tm_interface;

import android.content.Context;
import com.hkmc.telematics.hscan.tm_interface.milListener.HSMILListener;

/** Minimal compile-only signatures observed in the JS application. */
public class TM_HSCANAdapter {
    public void addMILStatusListener(Context context, HSMILListener listener) { }
    public void removeMILStatusListener(HSMILListener listener) { }
}
