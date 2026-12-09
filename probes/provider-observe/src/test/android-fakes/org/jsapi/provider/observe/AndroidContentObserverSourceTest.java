package org.jsapi.provider.observe;

import android.content.ContentResolver;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import org.jsapi.provider.ProviderReader;

public final class AndroidContentObserverSourceTest {
    private static final class FakeResolver extends ContentResolver {
        String uri;
        boolean descendants;
        int registered, unregistered;
        ContentObserver observer;
        public void registerContentObserver(Uri uri, boolean descendants, ContentObserver observer) {
            this.uri = uri.toString();
            this.descendants = descendants;
            this.observer = observer;
            registered++;
        }
        public void unregisterContentObserver(ContentObserver observer) {
            if (this.observer != observer) throw new AssertionError("wrong observer unregistered");
            unregistered++;
        }
    }
    private static void verify(FakeResolver resolver, String uri, boolean expected) throws Exception {
        AndroidContentObserverSource source = new AndroidContentObserverSource(resolver, new Handler());
        ProviderObserver.Registration reg = source.observe(uri, new ProviderObserver.Callback() {
            public void onChange(boolean selfChange, String changedUri) { }
        });
        if (!uri.equals(resolver.uri) || resolver.descendants != expected)
            throw new AssertionError("wrong URI/descendants for " + uri);
        reg.unregister();
    }
    public static void main(String[] args) throws Exception {
        FakeResolver resolver = new FakeResolver();
        verify(resolver, ProviderReader.VALET_STATS, true);
        verify(resolver, ProviderReader.ADDITIONAL_INFO, true);
        verify(resolver, ProviderReader.VEHICLE_INFO, false);
        if (resolver.registered != 3 || resolver.unregistered != 3)
            throw new AssertionError("registration lifecycle mismatch");
        System.out.println("Android observer adapter host fake checks: passed");
    }
}
