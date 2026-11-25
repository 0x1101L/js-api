package org.jsapi.micom.consumer;

import android.content.Context;
import org.jsapi.hscan.HscanReadClient;
import org.jsapi.hscan.HscanReadException;
import org.jsapi.micom.IgnitionObserver;
import org.jsapi.micom.MicomReadClient;
import org.jsapi.micom.MicomReadException;

/** Independent consumer compiled against both public JARs. */
public final class VehicleConsumerCompile {
    public float readSpeed(Context context) throws HscanReadException {
        return new HscanReadClient().readSpeed(context);
    }

    public IgnitionObserver observeIgnition(Context context, IgnitionObserver.Callback callback)
            throws MicomReadException {
        IgnitionObserver observer = new IgnitionObserver(context, callback);
        observer.start();
        return observer;
    }

    public MicomReadClient observeSpeed(Context context, MicomReadClient.Callback callback)
            throws MicomReadException {
        MicomReadClient client = new MicomReadClient(context, callback);
        client.start();
        return client;
    }
}
