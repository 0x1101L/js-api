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
        t.speed(60, 7000); t.hscanJs(0xc7, 0x22, low, 7000);
        check(Math.abs(t.jsFuelTrial(7000) - 60f / (75 * 0.04608f)) < 0.01, "batch average");
        check(Float.isNaN(t.jsFuelTrial(9000)), "fuel expiration");
        t.speed(60, 10000); t.hscanJs(0xc7, 0x22, low, 10000);
        check(Float.isNaN(t.jsFuelTrial(10000)), "fuel gap reset");
        t.clear(); check(Float.isNaN(t.jsFuelTrial(10001)), "fuel clear");
        System.out.println("PASS derived telemetry regression");
    }
}
