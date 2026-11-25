package org.jsapi.provider.observe;

import org.jsapi.provider.ProviderReader;

public final class ProviderObserverTest {
    private static int checks;
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static final class Fake implements ProviderObserver.Source {
        int registrations;
        int unregistrations;
        String uri;
        ProviderObserver.Callback callback;

        public ProviderObserver.Registration observe(String uri, ProviderObserver.Callback callback) {
            registrations++;
            this.uri = uri;
            this.callback = callback;
            return new ProviderObserver.Registration() {
                public void unregister() { unregistrations++; }
            };
        }
    }

    public static void main(String[] args) throws Exception {
        Fake fake = new Fake();
        ProviderObserver observer = new ProviderObserver(fake);
        check(fake.registrations == 0, "construction must not register");
        check(ProviderObserver.observesDescendants(ProviderReader.ADDITIONAL_INFO),
                "additional info watches child notifications");
        check(!ProviderObserver.observesDescendants(ProviderReader.VEHICLE_INFO),
                "other candidates retain exact URI observation");
        check(ProviderObserver.observesDescendants(ProviderReader.VALET_STATS),
                "valet watches row-specific notifications");
        try {
            observer.observe("content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/vehicle_info?x=1",
                    new ProviderObserver.Callback() {
                        public void onChange(boolean selfChange, String changedUri) { }
                    });
            throw new AssertionError("invalid URI accepted");
        } catch (IllegalArgumentException expected) { checks++; }
        check(fake.registrations == 0, "invalid URI reached source");

        final int[] changes = {0};
        final String[] changedUri = {null};
        ProviderObserver.Subscription subscription = observer.observe(
                "content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/vehicle_info",
                new ProviderObserver.Callback() {
                    public void onChange(boolean selfChange, String uri) {
                        changes[0]++;
                        changedUri[0] = uri;
                    }
                });
        check(fake.registrations == 1 && fake.uri.endsWith("/vehicle_info"), "exact URI registered");
        check(!subscription.isClosed(), "subscription starts open");
        fake.callback.onChange(false, fake.uri);
        check(changes[0] == 1 && fake.uri.equals(changedUri[0]), "change forwarded");
        subscription.close();
        check(fake.unregistrations == 1 && subscription.isClosed(), "close unregisters");
        subscription.close();
        check(fake.unregistrations == 1, "close is idempotent");
        ProviderObserver.Subscription additional = observer.observe(ProviderReader.ADDITIONAL_INFO,
                new ProviderObserver.Callback() {
                    public void onChange(boolean selfChange, String uri) { }
                });
        check(fake.registrations == 2 && ProviderReader.ADDITIONAL_INFO.equals(fake.uri),
                "additional info candidate reaches observer source");
        additional.close();
        check(fake.unregistrations == 2, "additional info subscription closes");
        ProviderObserver.Subscription valet = observer.observe(ProviderReader.VALET_STATS,
                new ProviderObserver.Callback() {
                    public void onChange(boolean selfChange, String uri) { }
                });
        check(fake.registrations == 3 && ProviderReader.VALET_STATS.equals(fake.uri),
                "valet candidate reaches observer source");
        valet.close();
        check(fake.unregistrations == 3, "valet subscription closes");
        System.out.println("ProviderObserver host fake checks: " + checks + " passed");
    }
}
