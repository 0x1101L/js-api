package org.jsapi.tester;

/**
 * Host-JVM check for the IBCMListener callback decode table. Asserts the table covers
 * every transaction code 1..24 exactly once, that the 7 cleanly-mapped void BCM getters
 * each point at a callback whose arity matches the source map, and that a decoded result
 * carries the method name and status args but never a value outside the status-only
 * policy.
 */
public final class RemoteStartATierCallbackMapHostTest {
    public static void main(String[] args) {
        int checks = 0;

        for (int txn = 1; txn <= 24; txn++) {
            RemoteStartATierCallbackMap.Callback cb = RemoteStartATierCallbackMap.bcmCallback(txn);
            if (cb == null) throw new AssertionError("missing callback for txn " + txn);
            if (cb.txn != txn) throw new AssertionError("txn mismatch for " + txn);
            if (cb.method == null || cb.method.length() == 0 || cb.args == null) {
                throw new AssertionError("empty callback row for txn " + txn);
            }
            checks++;
        }

        if (RemoteStartATierCallbackMap.bcmCallback(0) != null
                || RemoteStartATierCallbackMap.bcmCallback(25) != null) {
            throw new AssertionError("out-of-range txn must be unknown");
        }
        checks++;

        // The 7 void BCM getters that map cleanly to a dedicated callback, with expected arity.
        checks += expectMethod(14, "onParkBrakeStatusChanged", 1);
        checks += expectMethod(15, "onSideMirrorStatusChanged", 1);
        checks += expectMethod(3, "onDoorLockStateChanged", 1);
        checks += expectMethod(16, "onEcsStatusChanged", 9);
        checks += expectMethod(17, "onDriveModeChanged", 1);
        checks += expectMethod(18, "onRctaAlarmChanged", 2);
        checks += expectMethod(19, "onGearStatusInfoChanged", 2);

        // The one boolean-argument callback.
        RemoteStartATierCallbackMap.Callback fuel = RemoteStartATierCallbackMap.bcmCallback(7);
        if (fuel.args.length != 1 || fuel.args[0] != RemoteStartATierCallbackMap.ArgKind.BOOL) {
            throw new AssertionError("txn 7 must be a single boolean arg");
        }
        checks++;

        RemoteStartATierResult decoded =
                RemoteStartATierResult.callbackDecoded("com.hkmc.micom.bcm", "onDriveModeChanged(txn=17)", 17, "[2]");
        String line = decoded.toLine();
        String json = decoded.toJsonFragment();
        if (!line.contains("onDriveModeChanged") || !line.contains("[2]")
                || decoded.classification != RemoteStartATierResult.Classification.OK) {
            throw new AssertionError("decoded result formatting");
        }
        // Status-only: no VIN/GPS/phone/key fields exist on the result at all.
        if (json.contains("vin") || json.contains("gps") || json.contains("phone")
                || json.contains("key") || json.contains("token")) {
            throw new AssertionError("decoded result leaked a disallowed field");
        }
        checks++;

        System.out.println("RemoteStartATierCallbackMapHostTest: " + checks + " checks passed");
    }

    private static int expectMethod(int txn, String method, int arity) {
        RemoteStartATierCallbackMap.Callback cb = RemoteStartATierCallbackMap.bcmCallback(txn);
        if (!method.equals(cb.method)) {
            throw new AssertionError("txn " + txn + " expected " + method + " got " + cb.method);
        }
        if (cb.args.length != arity) {
            throw new AssertionError("txn " + txn + " expected arity " + arity + " got " + cb.args.length);
        }
        return 1;
    }
}
