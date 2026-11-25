package org.jsapi.micom;

import android.content.Context;
import com.hkmc.bcm.BCMManager;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.jsapi.micom.consumer.VehicleSessionConsumerCompile;

public final class VehicleDataSessionTest {
    private static final class Collector implements VehicleDataSession.Listener {
        final LinkedBlockingQueue<VehicleDataSession.Snapshot> events =
                new LinkedBlockingQueue<VehicleDataSession.Snapshot>();
        public void onChanged(VehicleDataSession.Snapshot snapshot) { events.add(snapshot); }
        VehicleDataSession.Snapshot next() throws Exception {
            VehicleDataSession.Snapshot value = events.poll(2, TimeUnit.SECONDS);
            if (value == null) throw new AssertionError("timed out waiting for state");
            return value;
        }
        VehicleDataSession.Snapshot waitFor(VehicleDataSession.Phase ignition,
                VehicleDataSession.Phase speed) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (System.nanoTime() < deadline) {
                VehicleDataSession.Snapshot value = next();
                if (value.ignition.phase == ignition && value.speed.phase == speed) return value;
            }
            throw new AssertionError("expected state not observed");
        }
        VehicleDataSession.Snapshot waitForValues(Boolean ignition, Integer speed) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (System.nanoTime() < deadline) {
                VehicleDataSession.Snapshot value = next();
                if (value.ignition.phase == VehicleDataSession.Phase.RECEIVED
                        && value.speed.phase == VehicleDataSession.Phase.RECEIVED
                        && ignition.equals(value.ignition.rawValue)
                        && speed.equals(value.speed.rawValue)) return value;
            }
            throw new AssertionError("expected raw callback values not observed");
        }
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) throws Exception {
        BCMManager bcm = new BCMManager();
        bcm.initial = Boolean.FALSE;
        com.hkmc.VehicleInfoManager.service = bcm;
        com.hkmc.micom.VehicleInfoManager.sendInitial = true;
        com.hkmc.micom.VehicleInfoManager.crossThreadCallback = true;
        Collector first = new Collector();
        VehicleDataSession session = new VehicleSessionConsumerCompile().open(new Context(), first);
        VehicleDataSession.Snapshot initial = first.next();
        check(initial.ignition.phase == VehicleDataSession.Phase.IDLE
                && initial.speed.phase == VehicleDataSession.Phase.IDLE, "initial state");
        VehicleDataSession.Snapshot received = first.waitForValues(Boolean.FALSE, Integer.valueOf(17));
        check(Boolean.FALSE.equals(received.ignition.rawValue)
                && Integer.valueOf(17).equals(received.speed.rawValue), "raw initial callbacks");
        check(bcm.adds == 1, "one ignition listener");
        Collector second = new Collector();
        VehicleDataSession.Subscription secondSubscription = session.subscribe(second);
        VehicleDataSession.Snapshot current = second.next();
        check(current.speed.rawValue.intValue() == 17, "subscriber sees current state");
        bcm.listener.onIgnitionChanged(true);
        check(Boolean.TRUE.equals(first.next().ignition.rawValue), "first receives update");
        check(Boolean.TRUE.equals(second.next().ignition.rawValue), "second receives update");
        secondSubscription.close();
        bcm.listener.onIgnitionChanged(false);
        check(Boolean.FALSE.equals(first.next().ignition.rawValue), "remaining subscription receives update");
        check(second.events.poll(100, TimeUnit.MILLISECONDS) == null, "unsubscribed consumer receives no later delivery");
        check(bcm.adds == 1 && bcm.removes == 0, "subscriptions share the session");
        bcm.failRemove = true;
        session.close();
        VehicleDataSession.Snapshot failed = first.waitFor(VehicleDataSession.Phase.CLOSED,
                VehicleDataSession.Phase.CLOSED);
        check(failed.ignition.closeError != null && failed.speed.closeError == null,
                "cleanup error per source");
        check(session.getSnapshot().ignition.rawValue.equals(Boolean.FALSE), "retains raw value");
        bcm.failRemove = false;
        session.close();
        VehicleDataSession.Snapshot closed = first.waitFor(VehicleDataSession.Phase.CLOSED,
                VehicleDataSession.Phase.CLOSED);
        check(closed.ignition.closeError == null && bcm.listener == null, "cleanup retry");

        com.hkmc.VehicleInfoManager.service = null;
        com.hkmc.micom.VehicleInfoManager.sendInitial = false;
        com.hkmc.micom.VehicleInfoManager.crossThreadCallback = false;
        Collector errorCollector = new Collector();
        VehicleDataSession partial = new VehicleSessionConsumerCompile().open(new Context(), errorCollector);
        VehicleDataSession.Snapshot partialState = errorCollector.waitFor(VehicleDataSession.Phase.ERROR,
                VehicleDataSession.Phase.WAITING);
        check(partialState.ignition.error.getReason() == MicomReadException.Reason.SERVICE_UNAVAILABLE,
                "ignition source error");
        check(partialState.speed.rawValue == null, "speed is awaiting its first callback");
        com.hkmc.micom.VehicleInfoManager.instance.listener.onVehicleSpeedChanged(0);
        partialState = errorCollector.waitFor(VehicleDataSession.Phase.ERROR,
                VehicleDataSession.Phase.RECEIVED);
        check(partialState.speed.rawValue.intValue() == 0, "zero differs from no callback");
        partial.close();
        partialState = errorCollector.waitFor(VehicleDataSession.Phase.CLOSED,
                VehicleDataSession.Phase.CLOSED);
        check(partialState.ignition.error != null, "source error retained on close");
        System.out.println("Vehicle data session independent consumer and host fake checks: passed");
    }
}
