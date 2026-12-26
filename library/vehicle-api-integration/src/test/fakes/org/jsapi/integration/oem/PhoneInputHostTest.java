package org.jsapi.integration.oem;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import java.util.Arrays;

/** Runs the real receiver against fake Android classes with the action and extra names of the OEM app. */
public final class PhoneInputHostTest {
    private static final String HF = "com.broadcom.bt.hfdevice.profile.action.";
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

    public static void main(String[] args) {
        final StringBuilder log = new StringBuilder();
        PhoneInput.Callback callback = new PhoneInput.Callback() {
            public void onLink(int state) { log.append("L").append(state).append(' '); }
            public void onBattery(int level) { log.append("B").append(level).append(' '); }
            public void onSignal(int strength, String carrier) { log.append("S").append(strength).append(carrier).append(' '); }
        };
        Context context = new Context();
        PhoneInput input = new PhoneInput(context, callback);
        input.start();
        input.start();
        check(context.sent.equals(Arrays.asList(HF + "ACTION_MOBIS_REQUEST_BT_BATTERY_INFO",
                HF + "ACTION_MOBIS_REQUEST_BT_CARRIER_INFO")), "queries sent once " + context.sent);
        context.deliver(new Intent(HF + "MOBIS_BT_BATTERY_LEVEL").putExtra("LEVEL", 3));
        context.deliver(new Intent(HF + "MOBIS_BT_SIGNAL_STRENGTH").putExtra("STRENGTH", 4).putExtra("ROAMING", 0).putExtra("CARRIER", "KT"));
        context.deliver(new Intent(HF + "CONNECTION_STATE_CHANGED").putExtra("android.bluetooth.profile.extra.STATE", 2));
        context.deliver(new Intent(HF + "MOBIS_BT_BATTERY_LEVEL"));
        context.deliver(new Intent(HF + "CONNECTION_STATE_CHANGED"));
        context.deliver(new Intent("android.bluetooth.adapter.action.STATE_CHANGED").putExtra("android.bluetooth.adapter.extra.STATE", 12));
        context.deliver(new Intent("android.bluetooth.adapter.action.STATE_CHANGED").putExtra("android.bluetooth.adapter.extra.STATE", 13));
        check("B3 S4KT L2 B-1 L0 ".equals(log.toString()), "events " + log);
        BroadcastReceiver late = context.receiver;
        input.close();
        input.close();
        check(context.receiver == null, "unregistered");
        late.onReceive(context, new Intent(HF + "MOBIS_BT_BATTERY_LEVEL").putExtra("LEVEL", 1));
        check("B3 S4KT L2 B-1 L0 ".equals(log.toString()), "event after close");

        Context denied = new Context();
        denied.bluetooth = false;
        try { new PhoneInput(denied, callback).start(); check(false, "started without BLUETOOTH"); }
        catch (SecurityException expected) { }
        check(denied.receiver == null && denied.sent.isEmpty(), "nothing registered without BLUETOOTH");

        Context refusing = new Context();
        refusing.refuseSend = true;
        PhoneInput retried = new PhoneInput(refusing, callback);
        try { retried.start(); check(false, "failure hidden"); } catch (IllegalStateException expected) { }
        check(refusing.receiver == null, "failed start leaves no receiver");
        refusing.refuseSend = false;
        retried.start();
        check(refusing.receiver != null, "start works after a failure");
        System.out.println("PASS PhoneInput broadcasts, queries, permission and close");
    }
}
