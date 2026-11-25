package org.jsapi.micom.consumer;

import android.content.Context;
import org.jsapi.micom.IgnitionObserver;
import org.jsapi.micom.MicomReadException;
import org.jsapi.micom.MicomReadClient;

public final class IgnitionConsumerCompile {
    public IgnitionObserver observe(Context context, IgnitionObserver.Callback callback)
            throws MicomReadException {
        IgnitionObserver observer = new IgnitionObserver(context, callback);
        observer.start();
        return observer;
    }

    public MicomReadClient observeSpeed(Context context, MicomReadClient.Callback callback)
            throws MicomReadException {
        MicomReadClient client = new MicomReadClient(context, callback);
        client.start();
        Integer latest = client.getLastSpeedRaw();
        return client;
    }
}
