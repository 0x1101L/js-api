package org.jsapi.integration.telemetry;

/** Dashboard regression inputs; these exercise calculations, not a vehicle or session. */
public final class DerivedTelemetryTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        Telemetry t = new Telemetry();
        t.clear(); t.profile(false, true, false);
        t.units(new byte[] {0,0,0}, 6000); t.speed(60, 6000);
        byte[] low = {50,0,0,0,0,0}, high = {100,0,0,0,0,0};
        t.hscanJs(0xc7, 0x22, low, 6000); t.hscanJs(0xc7, 0x22, high, 6000);
        long now = 6000;
        for (int i = 0; i < 31; i++) {
            now += 1000;
            t.speed(60, now); t.hscanJs(0xc7, 0x22, low, now); t.hscanJs(0xc7, 0x22, high, now);
            // 60 km/h covers half a kilometre in 30 s.
            if (i < 29) check(Float.isNaN(t.jsFuelTrial(now)), "shown after only " + (i + 1) + " s");
        }
        check(Math.abs(t.jsFuelTrial(now) - 60f / (75 * 0.04608f)) < 0.01, "batch average");
        check(Float.isNaN(t.jsFuelTrial(now + 2000)), "fuel expiration");
        t.speed(60, now += 3000); t.hscanJs(0xc7, 0x22, low, now);
        check(Float.isNaN(t.jsFuelTrial(now)), "fuel gap reset");
        t.clear(); check(Float.isNaN(t.jsFuelTrial(now + 1)), "fuel clear");
        // Coasting: distance without fuel is not an economy yet.
        t.units(new byte[] {0,0,0}, now);
        for (int i = 0; i < 40; i++) { now += 1000; t.speed(100, now); t.hscanJs(0xc7, 0x22, new byte[] {1,0,0,0,0,0}, now); }
        check(Float.isNaN(t.jsFuelTrial(now)), "too little fuel");
        System.out.println("PASS derived telemetry regression");
    }
}
