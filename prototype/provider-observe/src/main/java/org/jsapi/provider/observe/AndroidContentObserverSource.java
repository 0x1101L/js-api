package org.jsapi.provider.observe;

import android.content.ContentResolver;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;

import org.jsapi.provider.ProviderReader;

/** Android adapter; registration does not fetch provider data. */
public final class AndroidContentObserverSource implements ProviderObserver.Source {
    private final ContentResolver resolver;
    private final Handler handler;

    public AndroidContentObserverSource(ContentResolver resolver, Handler handler) {
        if (resolver == null) throw new IllegalArgumentException("resolver is required");
        this.resolver = resolver;
        this.handler = handler;
    }

    public ProviderObserver.Registration observe(final String uri, final ProviderObserver.Callback callback) {
        if (!ProviderReader.isAllowed(uri)) throw new IllegalArgumentException("URI not allowed");
        if (callback == null) throw new IllegalArgumentException("callback is required");
        final ContentObserver observer = new ContentObserver(handler) {
            @Override public void onChange(boolean selfChange) {
                callback.onChange(selfChange, uri);
            }

            @Override public void onChange(boolean selfChange, Uri changedUri) {
                callback.onChange(selfChange, changedUri == null ? uri : changedUri.toString());
            }
        };
        // Additional-info and Valet providers may notify a child URI after an insert.
        boolean descendants = ProviderObserver.observesDescendants(uri);
        resolver.registerContentObserver(Uri.parse(uri), descendants, observer);
        return new ProviderObserver.Registration() {
            private boolean registered = true;

            public synchronized void unregister() {
                if (!registered) return;
                resolver.unregisterContentObserver(observer);
                registered = false;
            }
        };
    }
}
