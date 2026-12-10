package com.hkmc.pgs;

import android.content.Context;

/** Compile-only Dashboard signatures; HMD5 ABI and permission are unverified. */
public class PgsManager {
    public PgsManager(Context context) { throw new UnsupportedOperationException("compile only"); }
    public void registerPgsStatusListener(PgsStatusListener listener) { throw new UnsupportedOperationException("compile only"); }
    public void unregisterPgsStatusListener(PgsStatusListener listener) { throw new UnsupportedOperationException("compile only"); }
}
