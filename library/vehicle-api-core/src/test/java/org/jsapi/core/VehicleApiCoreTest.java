package org.jsapi.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class VehicleApiCoreTest {
    private static int checks;

    public static void main(String[] args) {
        bluetoothMediaContract();
        fakeScenarioAndDumpDriveConsumerApi();
        decodedSamplesPreserveStateAndSourceOrder();
        realAdapterRoutesRegisteredDomains();
        stateStoreSubscriptionIsRemovable();
        controlRequestsRequireOptInAndRealAdapterFailsClosed();
        System.out.println("Vehicle API core checks: " + checks + " passed");
    }

    private static void bluetoothMediaContract() {
        byte[] input = new byte[] {1, 2};
        BluetoothMedia.AlbumArt image = BluetoothMedia.AlbumArt.image(input);
        input[0] = 9;
        byte[] output = image.getPng();
        output[0] = 8;
        equal(Byte.valueOf((byte) 1), Byte.valueOf(image.getPng()[0]), "art copies input and output");
        final List<SignalReading<?>> events = new ArrayList<SignalReading<?>>();
        FakeVehicleAdapter fake = new FakeVehicleAdapter().addSource("bt", BluetoothMedia.SIGNALS);
        equal(SignalState.NOT_RECEIVED, fake.readSignal(BluetoothMedia.ALBUM_ART).getState(), "waiting before sample");
        fake.subscribe(BluetoothMedia.ALBUM_ART, new SignalListener() {
            public void onSignal(SignalReading<?> reading) { events.add(reading); }
        });
        fake.start();
        fake.replay(FakeVehicleAdapter.bluetoothMediaScenario("bt", 100));
        equal(Integer.valueOf(4), Integer.valueOf(events.size()), "art updates and expiration delivered");
        equal(BluetoothMedia.AlbumArt.Kind.NONE, ((BluetoothMedia.AlbumArt) events.get(0).getValue()).getKind(), "no art");
        BluetoothMedia.AlbumArt def = (BluetoothMedia.AlbumArt) events.get(1).getValue();
        equal(BluetoothMedia.AlbumArt.Kind.DEFAULT, def.getKind(), "default art");
        equal(Integer.valueOf(1), def.getDefaultImageNum(), "default number");
        equal(BluetoothMedia.AlbumArt.Kind.IMAGE, ((BluetoothMedia.AlbumArt) events.get(2).getValue()).getKind(), "image art");
        equal(SignalState.STALE, fake.readSignal(BluetoothMedia.TRACK).getState(), "track expires on disconnect");
        equal(Boolean.FALSE, fake.readSignal(BluetoothMedia.CONNECTED).getValue(), "latest disconnected");
        BluetoothMedia.Track partial = new BluetoothMedia.Track("Example", null, null, null);
        equal(null, partial.artist, "partial metadata");
        fake.close();
    }

    private static void controlRequestsRequireOptInAndRealAdapterFailsClosed() {
        FakeVehicleAdapter fake = new FakeVehicleAdapter();
        Map<String, String> arguments = new HashMap<String, String>();
        arguments.put("temperature", "21");
        CommandRequest deniedRequest = new CommandRequest("climate.configure", arguments, false, false);
        arguments.put("temperature", "18");
        equal("21", deniedRequest.getArguments().get("temperature"),
                "request copies mutable argument maps");
        equal(CommandResult.State.DENIED, fake.request(deniedRequest).getState(),
                "request without explicit opt-in is denied");
        equal("OPT_IN_REQUIRED", fake.request(deniedRequest).getCode(),
                "missing opt-in has an explicit result code");
        equal(Integer.valueOf(0), Integer.valueOf(fake.getCommandHistory().size()),
                "a denied request is not recorded as a simulated command");

        CommandRequest dryRun = new CommandRequest("climate.configure",
                Collections.singletonMap("temperature", "21"), true, true);
        equal(CommandResult.State.DRY_RUN, fake.request(dryRun).getState(),
                "opted-in dry run validates without command simulation");
        equal(Integer.valueOf(1), Integer.valueOf(fake.getCommandHistory().size()),
                "opted-in dry run is recorded for inspection");

        fake.denyCommand("diagnostics.request", "PERMISSION_DENIED", "Fake denial");
        CommandRequest diagnostic = new CommandRequest("diagnostics.request",
                Collections.<String, String>emptyMap(), true, false);
        equal(CommandResult.State.DENIED, fake.request(diagnostic).getState(),
                "Fake can simulate a denied command");
        equal("PERMISSION_DENIED", fake.request(diagnostic).getCode(),
                "Fake preserves simulated denial details");

        fake.failCommand("media.command", "SIMULATED_FAILURE", "Fake failure");
        CommandRequest media = new CommandRequest("media.command",
                Collections.<String, String>emptyMap(), true, false);
        equal(CommandResult.State.FAILED, fake.request(media).getState(),
                "Fake can simulate a failed command");

        CommandRequest generic = new CommandRequest("future.command",
                Collections.<String, String>emptyMap(), true, false);
        equal(CommandResult.State.SIMULATED, fake.request(generic).getState(),
                "opted-in request is only recorded by Fake simulation");

        RealVehicleAdapter real = new RealVehicleAdapter();
        check(VehicleControlApi.class.isAssignableFrom(RealVehicleAdapter.class),
                "real adapter exposes the separate command request contract");
        equal(CommandResult.State.DENIED, real.request(deniedRequest).getState(),
                "real request without explicit opt-in is denied");
        equal("OPT_IN_REQUIRED", real.request(deniedRequest).getCode(),
                "real adapter reports missing opt-in");
        equal(CommandResult.State.DRY_RUN, real.request(dryRun).getState(),
                "real dry-run validates without invoking an OEM service");
        equal(CommandResult.State.UNSUPPORTED, real.request(diagnostic).getState(),
                "unverified real command ABI is not invoked");
        equal("API_MISMATCH", real.request(diagnostic).getCode(),
                "unverified command ABI has an explicit error code");
        check(!containsMethod(VehicleApi.class, "request"),
                "read-only VehicleApi has no command request method");
    }

    private static boolean containsMethod(Class<?> type, String name) {
        java.lang.reflect.Method[] methods = type.getMethods();
        for (java.lang.reflect.Method method : methods) {
            if (name.equals(method.getName())) return true;
        }
        return false;
    }

    private static void decodedSamplesPreserveStateAndSourceOrder() {
        FakeVehicleAdapter fake = new FakeVehicleAdapter()
                .addSource("micom", Arrays.asList("vehicle.speed"));
        VehicleDataCoordinator api = new VehicleDataCoordinator(fake, new SignalStateStore());

        SignalReading<?> missing = api.getLatestSignal("vehicle.speed");
        equal(SignalState.NOT_RECEIVED, missing.getState(), "no callback is not a zero value");
        check(missing.getValue() == null, "no callback has no interpreted value");

        SignalReading<Integer> zero = SignalDecoder.decodedSample("vehicle.speed",
                Integer.valueOf(0), Integer.valueOf(0), "km/h", "micom", 0L, true);
        api.start();
        equal(SignalState.NOT_RECEIVED, api.getLatestSignal("vehicle.speed").getState(),
                "source no-sample state is preserved during start");
        fake.publish(zero);
        SignalReading<?> receivedZero = api.getLatestSignal("vehicle.speed");
        equal(SignalState.AVAILABLE, receivedZero.getState(), "received zero is available");
        equal(Integer.valueOf(0), receivedZero.getValue(), "received zero is preserved");
        equal(Integer.valueOf(0), receivedZero.getRawValue(), "raw zero is preserved");
        equal("km/h", receivedZero.getUnit(), "unit metadata is preserved");

        SignalReading<Integer> newer = SignalDecoder.decodedSample("vehicle.speed",
                Integer.valueOf(41), Integer.valueOf(41), "mph", "micom", 10L, true);
        fake.publish(newer);
        SignalReading<Integer> older = SignalDecoder.decodedSample("vehicle.speed",
                Integer.valueOf(29), Integer.valueOf(29), "km/h", "micom", 9L, true);
        fake.publish(older);
        SignalReading<?> latest = api.getLatestSignal("vehicle.speed");
        equal(Integer.valueOf(41), latest.getValue(), "older same-source sample cannot replace current value");
        equal(Integer.valueOf(41), latest.getRawValue(), "older sample raw value is discarded with its reading");
        equal("mph", latest.getUnit(), "unit is not converted or replaced by an older reading");
        equal(Long.valueOf(10L), Long.valueOf(latest.getReceivedAtMillis()), "latest timestamp is preserved");

        SignalReading<Integer> invalid = SignalDecoder.decodedSample("vehicle.speed",
                Integer.valueOf(511), Integer.valueOf(511), "mph", "micom", 11L, false);
        fake.publish(invalid);
        SignalReading<?> rejected = api.getLatestSignal("vehicle.speed");
        equal(SignalState.ERROR, rejected.getState(), "received invalid sample is not marked as missing");
        equal("INVALID_SAMPLE", rejected.getErrorCode(), "invalid sample reason is explicit");
        check(rejected.getValue() == null, "invalid sample has no interpreted value");
        equal(Integer.valueOf(511), rejected.getRawValue(), "invalid raw sample remains inspectable");
        equal("mph", rejected.getUnit(), "invalid sample keeps its source unit");

        SignalReading<Integer> stale = SignalDecoder.decodedSample("vehicle.speed",
                Integer.valueOf(28), Integer.valueOf(28), "km/h", "micom", 10L, true);
        fake.publish(stale);
        equal(invalid, api.getLatestSignal("vehicle.speed"), "older callback cannot replace newer invalid state");
        api.close();
    }

    private static void fakeScenarioAndDumpDriveConsumerApi() {
        FakeVehicleAdapter fake = new FakeVehicleAdapter().addSource("hscan",
                Arrays.asList("vehicle.speed", "vehicle.gear"));
        FakeVehicleAdapter.Scenario scenario = new FakeVehicleAdapter.Scenario()
                .sourceStatus(SourceStatus.of("hscan", SourceStatus.State.READY, 100L))
                .reading(SignalReading.available("vehicle.speed", Integer.valueOf(42),
                        Integer.valueOf(42), "raw", "hscan", 101L));
        fake.replay(scenario);

        VehicleDataCoordinator api = new VehicleDataCoordinator(fake, new SignalStateStore());
        api.start();
        SignalReading<?> initial = api.getLatestSignal("vehicle.speed");
        equal(SignalState.AVAILABLE, initial.getState(), "scenario reading reaches state store");
        equal(Integer.valueOf(42), initial.getValue(), "scenario value preserved");
        equal(Integer.valueOf(42), initial.getRawValue(), "raw value preserved");
        equal("raw", initial.getUnit(), "unit preserved without interpretation");
        equal(Long.valueOf(101L), Long.valueOf(initial.getReceivedAtMillis()), "timestamp preserved");
        equal(SourceStatus.State.READY, api.getSourceStatus("hscan").getState(), "source status available");

        final List<SignalReading<?>> observed = new ArrayList<SignalReading<?>>();
        Subscription subscription = api.subscribe("vehicle.speed", new SignalListener() {
            public void onSignal(SignalReading<?> reading) { observed.add(reading); }
        });
        SignalReading<?> fresh = SignalReading.available("vehicle.speed", Integer.valueOf(57),
                Integer.valueOf(57), "raw", "hscan", 105L);
        fake.replayDump(Arrays.asList(fresh));
        equal(Integer.valueOf(57), api.getLatestSignal("vehicle.speed").getValue(), "dump replay updates latest value");
        equal(Integer.valueOf(1), Integer.valueOf(observed.size()), "dump replay notifies subscriber");

        fake.publish(SignalReading.state("vehicle.speed", null, Integer.valueOf(255), "raw",
                "hscan", 106L, SignalState.PERMISSION_DENIED, "PERMISSION_DENIED", "Read access denied."));
        equal(SignalState.PERMISSION_DENIED, api.getLatestSignal("vehicle.speed").getState(),
                "permission-denied signal state preserved");
        fake.setSourceStatus(new SourceStatus("hscan", SourceStatus.State.PERMISSION_DENIED,
                107L, "ACCESS_DENIED", "OEM service permission denied."));
        equal(SourceStatus.State.PERMISSION_DENIED, api.getSourceStatus("hscan").getState(),
                "permission-denied source transition preserved");

        fake.publish(SignalReading.unavailable("vehicle.speed", "hscan", 108L,
                SignalState.ERROR, "CALL_FAILED", "OEM call failed."));
        equal(SignalState.ERROR, api.getLatestSignal("vehicle.speed").getState(), "error state preserved");
        subscription.close();
        subscription.close();
        check(subscription.isClosed(), "subscription close is idempotent");
        int before = observed.size();
        fake.publish(SignalReading.available("vehicle.speed", Integer.valueOf(60),
                Integer.valueOf(60), "raw", "hscan", 109L));
        equal(Integer.valueOf(before), Integer.valueOf(observed.size()), "closed subscription receives no updates");

        api.close();
        equal(SignalState.CLOSED, api.readSignal("vehicle.speed").getState(), "closed coordinator reports closed state");
        equal(SourceStatus.State.CLOSED, api.getSourceStatus("hscan").getState(), "adapter close updates source status");
    }

    private static void realAdapterRoutesRegisteredDomains() {
        RealVehicleAdapter real = new RealVehicleAdapter();
        MemorySource source = new MemorySource("micom", "vehicle.ignition");
        real.registerDomain(source);
        equal(Arrays.asList("micom"), new ArrayList<String>(real.getSourceIds()), "real adapter lists registered domains");
        equal(SignalState.AVAILABLE, real.readSignal("vehicle.ignition").getState(), "real adapter routes signal reads");
        equal(SignalState.UNSUPPORTED, real.readSignal("vehicle.unknown").getState(), "unregistered signal is explicit");
        real.start();
        check(source.started, "real adapter starts registered domain sources");
        real.close();
        check(source.closed, "real adapter closes registered domain sources");

        RealVehicleAdapter duplicate = new RealVehicleAdapter();
        duplicate.registerDomain(new MemorySource("first", "vehicle.speed"));
        duplicate.registerDomain(new MemorySource("second", "vehicle.speed"));
        equal(Integer.valueOf(1), duplicate.readSignal("vehicle.speed").getValue(),
                "registration order resolves duplicate signal providers");
    }

    private static void stateStoreSubscriptionIsRemovable() {
        SignalStateStore store = new SignalStateStore();
        final List<SignalReading<?>> seen = new ArrayList<SignalReading<?>>();
        Subscription subscription = store.subscribe("vehicle.gear", new SignalListener() {
            public void onSignal(SignalReading<?> reading) { seen.add(reading); }
        });
        SignalReading<?> reading = SignalReading.available("vehicle.gear", "D", 4, null, "hscan", 1L);
        store.publish(reading);
        equal(Integer.valueOf(1), Integer.valueOf(seen.size()), "store notifies matching signal listeners");
        equal(reading, store.getLatest("vehicle.gear"), "store retains latest immutable reading");
        subscription.close();
        store.publish(SignalReading.available("vehicle.gear", "N", 3, null, "hscan", 2L));
        equal(Integer.valueOf(1), Integer.valueOf(seen.size()), "store removes closed listener");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static void equal(Object expected, Object actual, String message) {
        checks++;
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(message + ": expected=" + expected + ", actual=" + actual);
        }
    }

    private static final class MemorySource implements VehicleDataSource {
        private final String sourceId;
        private final List<String> signals;
        private final Map<String, SignalReading<?>> latest = new HashMap<String, SignalReading<?>>();
        private SourceStatus status;
        boolean started;
        boolean closed;

        MemorySource(String sourceId, String signalId) {
            this.sourceId = sourceId;
            this.signals = Arrays.asList(signalId);
            this.status = SourceStatus.of(sourceId, SourceStatus.State.INITIALIZING, 0L);
            int initialValue = ("micom".equals(sourceId) || "first".equals(sourceId)) ? 1 : 2;
            latest.put(signalId, SignalReading.available(signalId,
                    Integer.valueOf(initialValue), Integer.valueOf(initialValue), "raw", sourceId, 1L));
        }
        public String getSourceId() { return sourceId; }
        public Collection<String> getSupportedSignalIds() { return signals; }
        public SourceStatus getStatus() { return status; }
        public SignalReading<?> readSignal(String signalId) { return latest.get(signalId); }
        public Subscription subscribe(String signalId, SignalListener listener) {
            return new Subscription() {
                public void close() { }
                public boolean isClosed() { return false; }
            };
        }
        public void start() {
            started = true;
            status = SourceStatus.of(sourceId, SourceStatus.State.READY, 2L);
        }
        public void close() {
            closed = true;
            status = SourceStatus.of(sourceId, SourceStatus.State.CLOSED, 3L);
        }
    }
}
