package org.jsapi.integration;

import android.os.IBinder;
import android.os.Parcelable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import org.jsapi.core.SignalListener;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;
import org.jsapi.core.Subscription;
import org.jsapi.core.VehicleApi;
import org.jsapi.core.RealVehicleAdapter;
import org.jsapi.integration.ipc.ISignalListener;
import org.jsapi.integration.ipc.IVehicleApiService;
import org.jsapi.integration.ipc.VehicleApiClient;
import org.jsapi.integration.consumer.JsApiDashboardBridge;

/** Host-only Fake backend, client and Binder wire contract checks. */
public final class VehicleApiIntegrationHostTest {
    private static int checks;

    public static void main(String[] args) throws Exception {
        verifyDomainSourcesAreSpecificAdapters();
        checks += HscanVehicleDataSourceHostTest.run();
        verifyLocalClient();
        verifyDashboardBridge();
        verifyBinderWire();
        checks += MediaBluetoothWidgetEventHostTest.run();
        System.out.println("Vehicle API integration host checks: " + checks + " passed");
    }

    private static void verifyDomainSourcesAreSpecificAdapters() {
        check(!UnresolvedSurfaceVehicleDataSource.class.isAssignableFrom(
                ClimateVehicleDataSource.class),
                "Climate source no longer uses the generic unresolved placeholder");
        check(!UnresolvedSurfaceVehicleDataSource.class.isAssignableFrom(
                BodyVehicleDataSource.class),
                "Body source no longer uses the generic unresolved placeholder");
        check(!UnresolvedSurfaceVehicleDataSource.class.isAssignableFrom(
                NModeAppSurfaceVehicleDataSource.class),
                "N-mode source no longer uses the generic unresolved placeholder");

        RealVehicleAdapter real = new RealVehicleAdapter();
        real.registerDomain(new MicomVehicleDataSource(null));
        check(contains(real.getSignalIds(), MicomVehicleDataSource.SPEED_EVENT),
                "MICOM speed callback is present in the real adapter signal catalog");
        equal("micom-read", real.readSignal(MicomVehicleDataSource.SPEED_EVENT).getSourceId(),
                "MICOM speed callback retains its source ID before a callback arrives");
    }

    private static void verifyLocalClient() {
        PrototypeVehicleApiFactory.FakeVehicleBackend backend =
                PrototypeVehicleApiFactory.createFake();
        VehicleApiClient api = new VehicleApiClient(backend.getApi());
        check(api.isConnected(), "Local client starts connected");
        check(contains(PrototypeVehicleApiFactory.diagnosticSignalIds(),
                VehicleSignalIds.CLIMATE_DATC_STATUS), "DATC signal is in the public catalog");
        check(api.readSignal(VehicleSignalIds.BODY_DOOR_CALLBACK).getState()
                == SignalState.NOT_RECEIVED, "body signal routes through its fake domain");

        api.start();
        equal(SourceStatus.State.READY, api.getSourceStatus("climate-datc").getState(),
                "Fake DATC source starts");
        equal(SourceStatus.State.READY, api.getSourceStatus("body-bcm").getState(),
                "Fake BCM source starts");
        equal(SourceStatus.State.READY, api.getSourceStatus("nmode-app-surface").getState(),
                "Fake N-mode source starts");
        equal(SourceStatus.State.READY, api.getSourceStatus("media-bluetooth").getState(),
                "Fake media source starts");

        final List<SignalReading<?>> seen = new ArrayList<SignalReading<?>>();
        Subscription subscription = api.subscribe(VehicleSignalIds.CLIMATE_DATC_STATUS,
                new SignalListener() {
                    public void onSignal(SignalReading<?> reading) { seen.add(reading); }
                });
        SignalReading<?> climate = SignalReading.available(
                VehicleSignalIds.CLIMATE_DATC_STATUS, "scenario", "raw-scenario", null,
                "climate-datc", 10L);
        backend.getAdapter().publish(climate);
        equal(climate, api.getLatestSignal(VehicleSignalIds.CLIMATE_DATC_STATUS),
                "Fake DATC replay reaches VehicleApi latest state");
        equal(Integer.valueOf(1), Integer.valueOf(seen.size()),
                "Fake DATC replay reaches subscribers");

        MediaBluetoothVehicleDataSource.WidgetEvent widget =
                new MediaBluetoothVehicleDataSource.WidgetEvent(
                        "sample-title", "sample-artist", null, null,
                        Long.valueOf(1L), Long.valueOf(2L), Boolean.FALSE, null,
                        false, false);
        backend.getAdapter().publish(SignalReading.available(
                VehicleSignalIds.BLUETOOTH_AUDIO_WIDGET, widget, null, null,
                "media-bluetooth", 11L));
        Object replayed = api.getLatestSignal(VehicleSignalIds.BLUETOOTH_AUDIO_WIDGET).getValue();
        check(replayed instanceof MediaBluetoothVehicleDataSource.WidgetEvent,
                "Fake BT widget replay preserves the event type");
        equal("sample-title", ((MediaBluetoothVehicleDataSource.WidgetEvent) replayed).filename,
                "Fake BT widget replay preserves partial values");

        subscription.close();
        subscription.close();
        check(subscription.isClosed(), "Local subscription closes idempotently");
        Subscription active = api.subscribe(VehicleSignalIds.CLIMATE_DATC_STATUS,
                new SignalListener() {
                    public void onSignal(SignalReading<?> reading) { seen.add(reading); }
                });
        equal(Integer.valueOf(12), Integer.valueOf(api.getSourceStatuses().size()),
                "Local client exposes all source statuses");
        equal(climate, api.readSignal(VehicleSignalIds.CLIMATE_DATC_STATUS),
                "Local client delegates direct reads");
        api.close();
        api.close();
        check(active.isClosed(), "Local client closes outstanding subscriptions");
        check(!api.isConnected(), "Closed client disconnects");
        try {
            api.getLatestSignal(VehicleSignalIds.CLIMATE_DATC_STATUS);
            throw new AssertionError("Closed client should reject queries");
        } catch (IllegalStateException expected) {
            checks++;
        }
        equal(SourceStatus.State.CLOSED, backend.getApi().getSourceStatus("climate-datc").getState(),
                "Closing a local client closes its owned backend");
    }

    private static void verifyBinderWire() throws Exception {
        PrototypeVehicleApiFactory.FakeVehicleBackend backend =
                PrototypeVehicleApiFactory.createFake();
        Constructor<?> constructor = Class.forName("org.jsapi.integration.ipc.ApiServiceBinder")
                .getDeclaredConstructor(VehicleApi.class);
        constructor.setAccessible(true);
        IBinder binder = (IBinder) constructor.newInstance(backend.getApi());
        IVehicleApiService service = IVehicleApiService.Stub.asInterface(binder);
        check(service != binder, "Host Binder fixture exercises the remote proxy path");
        String signalId = VehicleSignalIds.BLUETOOTH_AUDIO_WIDGET;
        String sourceId = "media-bluetooth";
        service.start();
        check(service.getSourceStatus(sourceId).isReady(), "Source status crosses Binder proxy");
        equal(Integer.valueOf(12), Integer.valueOf(service.getSourceStatuses().size()),
                "Source status collection crosses Binder proxy");

        final List<SignalReading<?>> seen = new ArrayList<SignalReading<?>>();
        int subscriptionId = service.subscribe(signalId, new ISignalListener.Stub() {
            public void onSignal(SignalReading<?> reading) { seen.add(reading); }
        });
        check(subscriptionId > 0, "Binder reply returns a subscription ID");

        Object[] values = {
            null, "value", true, (byte) -3, (short) -270, 'A', 3, 40L, 2.5F, -1.2D,
            new byte[] {-1, 3}, new boolean[] {true, false}, new char[] {'가', 'z'},
            new short[] {Short.MIN_VALUE, Short.MAX_VALUE}, new int[] {1, 2},
            new long[] {1, 2}, new float[] {1.2F, -4F}, new double[] {1.2D, -4D},
            new String[] {"value", null},
            new PrototypeVehicleApiFactory.ProviderProbeSummary("FULL", 3, 5, true),
            new PrototypeVehicleApiFactory.DiagnosticBroadcastEvent(1, 2, 3),
            new MediaBluetoothVehicleDataSource.PhoneConnectionEvent(null, 0, 1),
            new MediaBluetoothVehicleDataSource.PhoneSignalEvent(4, null, "carrier", true),
            new MediaBluetoothVehicleDataSource.WidgetEvent(
                    null, "artist", 0, null, Long.valueOf(1L), Long.valueOf(2L),
                    Boolean.TRUE, null, true, false)
        };
        for (int i = 0; i < values.length; i++) {
            SignalReading<?> input = SignalReading.state(signalId, values[i], values[i],
                    "unit", sourceId, System.currentTimeMillis() + 1000L + i,
                    SignalState.STALE, "TEST", "host probe");
            backend.getAdapter().publish(input);
            verifyReading(input, service.readSignal(signalId), "direct query");
            verifyReading(input, service.getLatestSignal(signalId), "latest query");
            verifyReading(input, seen.get(i), "callback");
        }
        equal(Integer.valueOf(values.length), Integer.valueOf(seen.size()),
                "Binder subscription delivers only the published readings");
        service.unsubscribe(subscriptionId);
        backend.getAdapter().publish(SignalReading.available(signalId, new Object(), null, null,
                sourceId, System.currentTimeMillis() + 10000L));
        SignalReading<?> unsupported = service.getLatestSignal(signalId);
        equal(SignalState.ERROR, unsupported.getState(), "Unknown objects become typed IPC errors");
        equal("IPC_VALUE_UNSUPPORTED", unsupported.getErrorCode(), "IPC error identifies the cause");
        equal(Integer.valueOf(values.length), Integer.valueOf(seen.size()),
                "Binder unsubscribe removes the callback");
        backend.getApi().close();
    }

    private static void verifyDashboardBridge() {
        PrototypeVehicleApiFactory.FakeVehicleBackend backend =
                PrototypeVehicleApiFactory.createFake();
        VehicleApiClient client = new VehicleApiClient(backend.getApi());
        client.start();
        final List<SignalReading<?>> seen = new ArrayList<SignalReading<?>>();
        JsApiDashboardBridge bridge = new JsApiDashboardBridge(client,
                Arrays.asList(VehicleSignalIds.NMODE_POWER,
                        VehicleSignalIds.BLUETOOTH_AUDIO_WIDGET,
                        JsApiDashboardBridge.IGNITION_SIGNAL_ID), new SignalListener() {
                    public void onSignal(SignalReading<?> reading) { seen.add(reading); }
                });
        bridge.setProfileSupported(true);
        bridge.start();
        long sampleTime = System.currentTimeMillis() + 100L;
        SignalReading<?> power = dashboardPower(sampleTime++);
        backend.getAdapter().publish(power);
        equal(Integer.valueOf(0), Integer.valueOf(seen.size()),
                "Dashboard bridge keeps telemetry gated until ignition is on");

        SignalReading<?> ignition = SignalReading.available(
                JsApiDashboardBridge.IGNITION_SIGNAL_ID, Boolean.TRUE, Boolean.TRUE,
                null, "micom-read", sampleTime++);
        backend.getAdapter().publish(ignition);
        equal(Integer.valueOf(1), Integer.valueOf(seen.size()),
                "Dashboard bridge delivers ignition state while changing the gate");
        equal(ignition, seen.get(0), "Dashboard bridge forwards ignition reading");

        SignalReading<?> powered = dashboardPower(sampleTime++);
        backend.getAdapter().publish(powered);
        equal(Integer.valueOf(2), Integer.valueOf(seen.size()),
                "Supported profile and ignition allow telemetry");
        check(powered == seen.get(1), "Dashboard bridge preserves the original reading object");

        bridge.setProfileSupported(false);
        backend.getAdapter().publish(dashboardPower(sampleTime++));
        equal(Integer.valueOf(2), Integer.valueOf(seen.size()),
                "Unsupported profile gates telemetry callbacks");
        bridge.setProfileSupported(true);
        bridge.setIgnitionOn(false);
        backend.getAdapter().publish(dashboardPower(sampleTime++));
        equal(Integer.valueOf(2), Integer.valueOf(seen.size()),
                "Ignition-off gates telemetry callbacks");
        bridge.setIgnitionOn(true);
        backend.getAdapter().publish(dashboardPower(sampleTime++));
        equal(Integer.valueOf(3), Integer.valueOf(seen.size()),
                "Consumer power callback can reopen the ignition gate");

        SignalReading<?> ignitionOff = SignalReading.available(
                JsApiDashboardBridge.IGNITION_SIGNAL_ID, Boolean.FALSE, Boolean.FALSE,
                null, "micom-read", sampleTime++);
        backend.getAdapter().publish(ignitionOff);
        equal(Integer.valueOf(4), Integer.valueOf(seen.size()),
                "Dashboard bridge delivers ignition-off and closes the gate");
        check(ignitionOff == seen.get(3), "Dashboard bridge preserves ignition-off reading");
        backend.getAdapter().publish(dashboardPower(sampleTime++));
        equal(Integer.valueOf(4), Integer.valueOf(seen.size()),
                "MICOM ignition-off callback gates later telemetry");

        bridge.stop();
        backend.getAdapter().publish(dashboardPower(sampleTime++));
        equal(Integer.valueOf(4), Integer.valueOf(seen.size()),
                "Dashboard bridge stop removes its subscriptions");
        check(client.isConnected(), "Dashboard bridge stop leaves the shared client connected");
        bridge.close();
        bridge.close();
        client.close();
    }

    private static SignalReading<?> dashboardPower(long receivedAtMillis) {
        return SignalReading.available(VehicleSignalIds.NMODE_POWER,
                "power-sample", "raw-power", "application input; unit unverified",
                "nmode-app-surface", receivedAtMillis);
    }

    private static void verifyReading(SignalReading<?> expected, SignalReading<?> actual,
            String label) throws IllegalAccessException {
        equal(expected.getSignalId(), actual.getSignalId(), label + " signal ID");
        equal(expected.getSourceId(), actual.getSourceId(), label + " source ID");
        equal(expected.getReceivedAtMillis(), actual.getReceivedAtMillis(), label + " timestamp");
        equal(expected.getUnit(), actual.getUnit(), label + " unit");
        equal(expected.getState(), actual.getState(), label + " state");
        equal(expected.getErrorCode(), actual.getErrorCode(), label + " error");
        equal(expected.getDetail(), actual.getDetail(), label + " detail");
        verifyValue(expected.getValue(), actual.getValue(), label + " value");
        verifyValue(expected.getRawValue(), actual.getRawValue(), label + " raw value");
    }

    private static void verifyValue(Object expected, Object actual, String label)
            throws IllegalAccessException {
        if (expected instanceof Parcelable) {
            equal(expected.getClass(), actual.getClass(), label + " type");
            check(expected != actual, label + " is reconstructed from the parcel");
            for (Field field : expected.getClass().getFields()) {
                if (!Modifier.isStatic(field.getModifiers())) {
                    equal(field.get(expected), field.get(actual), label + "." + field.getName());
                }
            }
        } else if (expected != null && expected.getClass().isArray()) {
            equal(expected.getClass(), actual.getClass(), label + " type");
            check(Arrays.deepEquals(new Object[] {expected}, new Object[] {actual}),
                    label + " contents");
        } else {
            equal(expected, actual, label);
        }
    }

    private static boolean contains(Collection<String> values, String expected) {
        return values.contains(expected);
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
}
