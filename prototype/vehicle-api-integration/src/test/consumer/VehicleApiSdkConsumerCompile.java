package consumer;

import android.content.Context;
import android.content.Intent;
import org.jsapi.core.SignalListener;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SourceStatus;
import org.jsapi.core.Subscription;
import org.jsapi.core.CommandRequest;
import org.jsapi.core.CommandResult;
import org.jsapi.core.FakeVehicleAdapter;
import org.jsapi.core.VehicleControlApi;
import org.jsapi.core.VehicleApi;
import org.jsapi.integration.PrototypeVehicleApiFactory;
import org.jsapi.integration.consumer.JsApiDashboardBridge;
import org.jsapi.integration.ipc.ApiService;
import org.jsapi.integration.ipc.VehicleApiClient;
import java.util.Collections;

/** Compiles like an external app with only js-api-sdk and the Android platform API. */
public final class VehicleApiSdkConsumerCompile {
    private VehicleApiSdkConsumerCompile() { }

    public static void consumeInProcess(Context context) {
        VehicleApi api = PrototypeVehicleApiFactory.create(context);
        consume(api);
    }

    public static void consumeFake() {
        PrototypeVehicleApiFactory.FakeVehicleBackend backend =
                PrototypeVehicleApiFactory.createFake();
        VehicleApiClient client = new VehicleApiClient(backend.getApi());
        client.start();
        JsApiDashboardBridge bridge = new JsApiDashboardBridge(client,
                Collections.singletonList("hscan.speed"), new SignalListener() {
                    public void onSignal(SignalReading<?> reading) { reading.getValue(); }
                });
        bridge.setProfileSupported(true);
        bridge.start();
        bridge.close();
        client.close();
    }

    public static void consumeFakeControlRequest() {
        VehicleControlApi controls = new FakeVehicleAdapter();
        CommandResult result = controls.request(new CommandRequest("example.request",
                Collections.<String, String>emptyMap(), true, true));
        if (result != null) result.getState();
    }

    public static void consumeBoundService(Context context) {
        VehicleApiClient client = VehicleApiClient.bind(context,
                new Intent(context, SampleApiService.class),
                new VehicleApiClient.ConnectionListener() {
                    public void onConnected(VehicleApiClient connected) {
                        SignalReading<?> reading = connected.readSignal("hscan.speed");
                        if (reading != null) reading.getValue();
                        Subscription subscription = connected.subscribe("hscan.speed",
                                new SignalListener() {
                                    public void onSignal(SignalReading<?> update) {
                                        update.getValue();
                                    }
                                });
                        subscription.close();
                    }

                    public void onDisconnected(VehicleApiClient disconnected) { }
                });
        client.close();
    }

    /** Example service host; a consuming app declares its subclass in its manifest. */
    public static final class SampleApiService extends ApiService {
        protected VehicleApi createVehicleApi(Context context) {
            return PrototypeVehicleApiFactory.create(context);
        }
    }

    private static void consume(VehicleApi api) {
        api.start();
        SignalReading<?> reading = api.readSignal("hscan.speed");
        if (reading != null) {
            Object value = reading.getValue();
            Object rawValue = reading.getRawValue();
            String unit = reading.getUnit();
            long receivedAt = reading.getReceivedAtMillis();
        }
        SourceStatus status = api.getSourceStatus("hscan-read");
        Subscription subscription = api.subscribe("hscan.speed", new SignalListener() {
            public void onSignal(SignalReading<?> update) { update.getState(); }
        });
        subscription.close();
        api.close();
    }
}
