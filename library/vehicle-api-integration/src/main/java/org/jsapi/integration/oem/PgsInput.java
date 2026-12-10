package org.jsapi.integration.oem;

import android.content.Context;
import com.hkmc.pgs.PgsManager;
import com.hkmc.pgs.PgsStatusListener;

/** Optional Dashboard PGS callback; HMD5 compatibility and permission are unverified. */
public final class PgsInput {
    public interface Callback { void onView(int view); }
    private final PgsManager manager;
    private final PgsStatusListener listener;
    private boolean closed, starting, registered;
    private volatile boolean accepting;

    public PgsInput(Context context, final Callback callback) {
        if (context == null || callback == null) throw new IllegalArgumentException("context and callback required");
        manager = new PgsManager(context);
        listener = new PgsStatusListener() {
            public void onRVMViewStatusChanged(int view) { if (accepting) callback.onView(view); }
        };
    }
    public void start() {
        synchronized (this) {
            if (closed) throw new IllegalStateException("PGS closed");
            if (starting || registered) return;
            starting = true; accepting = true;
        }
        boolean success = false;
        try { manager.registerPgsStatusListener(listener); success = true; }
        finally {
            boolean remove;
            synchronized (this) { starting = false; registered = true; remove = closed || !success; if (!success) accepting = false; }
            if (remove) remove();
        }
    }
    public void close() {
        synchronized (this) { closed = true; accepting = false; if (starting || !registered) return; }
        remove();
    }
    private synchronized void remove() {
        if (!registered) return;
        manager.unregisterPgsStatusListener(listener);
        registered = false;
    }
}
