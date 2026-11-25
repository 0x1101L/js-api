package com.hkmc.telematics.hscan.tm_interface.RSSListener;

/** Test fake for the observed RSS status accessor; not included in the public JAR. */
public class HSRSSSignalStatus {
    public static boolean failAbs;
    public static boolean failTcs;
    public static boolean failEsp;
    private final boolean abs;
    private final boolean tcs;
    private final boolean esp;

    public HSRSSSignalStatus(boolean abs) { this(abs, false, false); }
    public HSRSSSignalStatus(boolean abs, boolean tcs) { this(abs, tcs, false); }
    public HSRSSSignalStatus(boolean abs, boolean tcs, boolean esp) {
        this.abs = abs;
        this.tcs = tcs;
        this.esp = esp;
    }

    public boolean getAbs() {
        if (failAbs) throw new IllegalStateException("RSS ABS getter");
        return abs;
    }

    public boolean getTcs() {
        if (failTcs) throw new IllegalStateException("RSS TCS getter");
        return tcs;
    }

    public boolean getEsp() {
        if (failEsp) throw new IllegalStateException("RSS ESP getter");
        return esp;
    }
}
