package consumer;

import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalListener;
import org.jsapi.core.SourceStatus;
import org.jsapi.core.Subscription;
import org.jsapi.core.VehicleApi;
import org.jsapi.core.CommandRequest;
import org.jsapi.core.CommandResult;
import org.jsapi.core.VehicleControlApi;
import java.util.Collections;

/** Public SDK surface checked from a consumer package. */
public final class VehicleApiConsumerCompile {
    private VehicleApiConsumerCompile() { }

    public static void consume(VehicleApi api) {
        SignalReading<?> current = api.getLatestSignal("vehicle.speed");
        SourceStatus source = api.getSourceStatus("micom");
        Subscription subscription = api.subscribe("vehicle.speed", new SignalListener() {
            public void onSignal(SignalReading<?> reading) {
                Object value = reading.getValue();
                Object raw = reading.getRawValue();
                String unit = reading.getUnit();
                long receivedAt = reading.getReceivedAtMillis();
                if (value == raw || unit != null || receivedAt < 0L) {
                    throw new AssertionError("Compile-only API usage");
                }
            }
        });
        if (current != null && source != null) subscription.close();
    }

    public static void requestThroughSeparateContract(VehicleControlApi api) {
        CommandResult result = api.request(new CommandRequest("example.request",
                Collections.<String, String>emptyMap(), true, true));
        if (result != null) result.getState();
    }
}
