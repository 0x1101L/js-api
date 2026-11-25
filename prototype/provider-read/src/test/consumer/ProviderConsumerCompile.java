package org.jsapi.provider.consumer;

import android.content.ContentResolver;
import android.os.Handler;
import org.jsapi.provider.AndroidProviderSource;
import org.jsapi.provider.ProviderReader;
import org.jsapi.provider.observe.AndroidContentObserverSource;
import org.jsapi.provider.observe.ProviderObserver;

/** API 17 compilation of an app using the packaged read and observer APIs. */
public final class ProviderConsumerCompile {
    public ProviderReader.Result read(ContentResolver resolver) {
        return new ProviderReader(new AndroidProviderSource(resolver)).query(ProviderReader.VEHICLE_INFO);
    }

    public ProviderObserver.Subscription observe(ContentResolver resolver, Handler handler,
            ProviderObserver.Callback callback) throws Exception {
        ProviderObserver observer = new ProviderObserver(new AndroidContentObserverSource(resolver, handler));
        return observer.observe(ProviderReader.VEHICLE_INFO, callback);
    }
}
