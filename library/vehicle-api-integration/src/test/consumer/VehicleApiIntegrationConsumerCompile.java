package org.jsapi.integration.consumer;

import android.content.Context;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalListener;
import org.jsapi.core.VehicleApi;
import org.jsapi.integration.MediaBluetoothVehicleDataSource;
import org.jsapi.integration.PrototypeVehicleApiFactory;

/** Compile fixture for the real and fake domain catalog contracts. */
public final class VehicleApiIntegrationConsumerCompile {
    private VehicleApiIntegrationConsumerCompile() { }

    public static void compile(Context context) {
        VehicleApi real = PrototypeVehicleApiFactory.create(context);
        real.subscribe(MediaBluetoothVehicleDataSource.AUDIO_WIDGET, new SignalListener() {
            public void onSignal(SignalReading<?> reading) { }
        });

        PrototypeVehicleApiFactory.FakeVehicleBackend fake =
                PrototypeVehicleApiFactory.createFake();
        fake.getAdapter().publish(SignalReading.available(
                MediaBluetoothVehicleDataSource.AUDIO_WIDGET,
                new MediaBluetoothVehicleDataSource.WidgetEvent(
                        "Title", "Artist", null, null, null, null, null, null, false, false),
                null, null, "media-bluetooth", 1L));
        fake.getApi().start();
        fake.getApi().readSignal(MediaBluetoothVehicleDataSource.AUDIO_WIDGET);
        fake.getApi().close();
    }
}
