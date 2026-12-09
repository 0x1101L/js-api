package org.jsapi.integration.oem;

import android.content.Context;
import com.hkmc.micom.NModeListener;
import com.hkmc.micom.NModeManager;

/** Optional OEM listener matching the Dashboard adapter. Runtime support is vehicle dependent. */
public final class NModeInput {
    public interface Callback {
        void onPacket(String kind, byte[] payload);
    }

    private final NModeManager manager;
    private final NModeListener listener;
    private volatile boolean accepting;
    private boolean starting;
    private boolean removing;
    private boolean needsRemoval;
    private boolean closed;

    public NModeInput(Context context, final Callback callback) {
        if (context == null || callback == null) throw new IllegalArgumentException("context and callback required");
        manager = new NModeManager(context);
        listener = new NModeListener() {
            public void onPowerTorqueTurboBoostReceived(byte[] payload) { deliver("rpm", payload); }
            public void onGForceDataReceived(byte[] payload) { deliver("gforce", payload); }
            public void onOilCoolantTemperature(byte[] payload) { deliver("temperatures", payload); }
            public void onSpeedTempUnitTempReceived(byte[] payload) { deliver("units", payload); }
            public void onNAddInfoReceived(byte[] payload) { deliver("additional", payload); }
            // Some firmware variants expose this callback without declaring it in the baseline stub.
            public void onNModeZeroSpeedChanged(byte[] payload) { deliver("wheels", payload); }
            private void deliver(String kind, byte[] payload) {
                if (accepting && payload != null) callback.onPacket(kind, payload.clone());
            }
        };
    }

    public void start() {
        synchronized (this) {
            if (closed) throw new IllegalStateException("N-mode input closed");
            if (starting || needsRemoval) return;
            starting = true;
            needsRemoval = true;
            accepting = true;
        }
        boolean registered = false;
        try {
            manager.registerNModeListener(listener);
            registered = true;
        } finally {
            boolean cleanUp;
            synchronized (this) {
                starting = false;
                cleanUp = !registered || closed;
                if (cleanUp) {
                    accepting = false;
                    removing = true;
                }
            }
            if (cleanUp) {
                try {
                    removeListener();
                } catch (RuntimeException ignored) {
                    // A failed unregister can be retried by close().
                } catch (LinkageError ignored) {
                    // Preserve the original registration error.
                }
            }
        }
    }

    public void close() {
        synchronized (this) {
            closed = true;
            accepting = false;
            if (!needsRemoval || starting || removing) return;
            removing = true;
        }
        removeListener();
    }

    private void removeListener() {
        boolean removed = false;
        try {
            manager.unregisterNModeListener(listener);
            removed = true;
        } finally {
            synchronized (this) {
                if (removed) needsRemoval = false;
                removing = false;
            }
        }
    }
}
