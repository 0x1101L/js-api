package org.jsapi.micom.consumer;

import android.content.Context;
import org.jsapi.micom.VehicleDataSession;

/** A separately compiled application consumer of the public client JAR. */
public final class VehicleSessionConsumerCompile {
    public VehicleDataSession open(Context context, VehicleDataSession.Listener listener) {
        VehicleDataSession session = new VehicleDataSession(context);
        session.subscribe(listener);
        session.start();
        return session;
    }
}
