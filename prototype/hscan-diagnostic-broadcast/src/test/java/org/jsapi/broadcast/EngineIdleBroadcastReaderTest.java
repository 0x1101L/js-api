package org.jsapi.broadcast;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;

public class EngineIdleBroadcastReaderTest {
    private static final class FakeContext extends Context {
        BroadcastReceiver receiver; String action; int registrations; int removals; boolean fail;
        public Intent registerReceiver(BroadcastReceiver r, IntentFilter f) {
            if (fail) throw new SecurityException(); receiver = r; action = f.action; registrations++; return null;
        }
        public void unregisterReceiver(BroadcastReceiver r) { if (r != receiver) throw new AssertionError(); removals++; }
    }
    private static final class Events implements EngineIdleBroadcastReader.Callback {
        int count = -1; int good; int malformed;
        public void onEngineIdleNotification(int value) { count = value; good++; }
        public void onMalformedBroadcast() { malformed++; }
    }
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        FakeContext context = new FakeContext(); Events events = new Events();
        EngineIdleBroadcastReader reader = new EngineIdleBroadcastReader(context, events);
        check(context.registrations == 0); reader.register(); reader.register();
        check(context.registrations == 1 && EngineIdleBroadcastReader.ACTION.equals(context.action));
        context.receiver.onReceive(context, new Intent("other")); check(events.good == 0 && events.malformed == 0);
        context.receiver.onReceive(context, new Intent(EngineIdleBroadcastReader.ACTION)); check(events.malformed == 1);
        Bundle extras = new Bundle(); extras.put(EngineIdleBroadcastReader.EXTRA_COUNT, "1");
        context.receiver.onReceive(context, new Intent(EngineIdleBroadcastReader.ACTION).setExtras(extras)); check(events.malformed == 2);
        extras.put(EngineIdleBroadcastReader.EXTRA_COUNT, Integer.valueOf(3));
        context.receiver.onReceive(context, new Intent(EngineIdleBroadcastReader.ACTION).setExtras(extras)); check(events.good == 1 && events.count == 3);
        reader.unregister(); reader.unregister(); check(context.removals == 1);
        context.receiver.onReceive(context, new Intent(EngineIdleBroadcastReader.ACTION).setExtras(extras)); check(events.good == 1);
        FakeContext denied = new FakeContext(); denied.fail = true;
        try { new EngineIdleBroadcastReader(denied, events).register(); throw new AssertionError(); }
        catch (BroadcastReadException e) { check(e.getReason() == BroadcastReadException.Reason.REGISTER_FAILED); }
        System.out.println("Engine idle receiver host fake checks: passed");
    }
}
