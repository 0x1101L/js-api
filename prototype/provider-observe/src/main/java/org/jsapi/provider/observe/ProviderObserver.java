package org.jsapi.provider.observe;

import org.jsapi.provider.ProviderReader;

/** Explicit provider URI observer registration; it never queries or stores provider data. */
public final class ProviderObserver {
    public interface Callback {
        void onChange(boolean selfChange, String changedUri);
    }

    public interface Registration {
        void unregister() throws Exception;
    }

    public interface Source {
        Registration observe(String uri, Callback callback) throws Exception;
    }

    public static final class Subscription {
        private Registration registration;

        private Subscription(Registration registration) {
            this.registration = registration;
        }

        public synchronized boolean isClosed() {
            return registration == null;
        }

        public synchronized void close() throws Exception {
            if (registration == null) return;
            registration.unregister();
            registration = null;
        }
    }

    private final Source source;

    public ProviderObserver(Source source) {
        if (source == null) throw new IllegalArgumentException("source is required");
        this.source = source;
    }

    static boolean observesDescendants(String uri) {
        return ProviderReader.ADDITIONAL_INFO.equals(uri)
                || ProviderReader.VALET_STATS.equals(uri);
    }

    public Subscription observe(String uri, Callback callback) throws Exception {
        if (!ProviderReader.isAllowed(uri)) throw new IllegalArgumentException("URI not allowed");
        if (callback == null) throw new IllegalArgumentException("callback is required");
        Registration registration = source.observe(uri, callback);
        if (registration == null) throw new IllegalStateException("source returned no registration");
        return new Subscription(registration);
    }
}
