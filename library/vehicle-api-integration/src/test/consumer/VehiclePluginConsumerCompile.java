package consumer;

import android.content.Context;
import org.jsapi.core.Subscription;
import org.jsapi.integration.plugin.JsApi;
import org.jsapi.plugin.VehicleSession;
import org.jsapi.plugin.VehicleType;

/** Compiles against only the vehicle plugin JAR and Android API 17. */
public final class VehiclePluginConsumerCompile {
    private VehiclePluginConsumerCompile() { }

    public static void consumePlugin(Context context) {
        VehicleSession session = JsApi.open(context, VehicleType.JS_KR,
                VehicleSession.Settings.profileDefaults(true));
        try {
            session.getStatus();
            session.getSignal("vehicle.speed");
            session.getSignals(java.util.Arrays.asList("transmission.selector", "transmission.gear"))
                    .get("transmission.gear").getState();
            session.getRawSnapshot();
            Subscription status = session.subscribeStatus(new VehicleSession.StatusListener() {
                public void onStatus(VehicleSession.Status update) { update.getMode(); }
            });
            status.close();
        } finally {
            session.close();
            session.isTerminated();
        }
    }
}
