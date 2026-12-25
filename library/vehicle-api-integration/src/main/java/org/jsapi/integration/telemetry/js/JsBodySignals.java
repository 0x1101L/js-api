package org.jsapi.integration.telemetry.js;

/**
 * JS switches and counters that need no unit setting or second input. Layouts are those of opendbc
 * hyundai_can.dbc (CGW1, CLU12, ESP12, TCS13), compared with the 2026-12-25 vehicle traces.
 */
public final class JsBodySignals {
    public interface Sink {
        void signal(String id, Object value, String unit, long at);
        void unavailable(String id, long at);
    }
    public static final String[] IDS = {"body.turn_signal.left", "body.turn_signal.right", "body.parking_brake",
            "driver.brake_pedal", "vehicle.odometer", "chassis.yaw_rate"};
    /** The lamp bit follows the flashing (0.7 s period), so a lit lamp counts as on for this long. */
    static final long BLINK_HOLD_MS = 1000;
    private final long[] litAt = {-1, -1};

    public void clear() { litAt[0] = -1; litAt[1] = -1; }

    public void receive(int function, byte[] b, long now, Sink sink) {
        if (function == 0x01 && b.length == 8) {
            blinker(0, (b[2] >> 3) & 3, now, sink);
            blinker(1, (b[7] >> 6) & 3, now, sink);
            state(IDS[2], (b[7] >> 4) & 3, now, sink);
        } else if (function == 0x1b && b.length == 8) {
            state(IDS[3], (b[7] >> 4) & 1, now, sink);
        } else if (function == 0x03 && b.length == 4) {
            int raw = (b[0] & 255) | ((b[1] & 255) << 8) | ((b[2] & 255) << 16);
            if (raw == 0xffffff) sink.unavailable(IDS[4], now);
            else sink.signal(IDS[4], Float.valueOf(raw / 10f), "km", now);
        } else if (function == 0x13 && b.length == 8) {
            int raw = (b[5] & 255) | ((b[6] & 31) << 8);
            // Bits 53 and 54 are the sensor's own status and diagnosis flags.
            if (raw == 8191 || (b[6] & 0x60) != 0) sink.unavailable(IDS[5], now);
            // The record counts a left turn as positive; the API follows chassis.steering_angle, where left is negative.
            else sink.signal(IDS[5], Float.valueOf((4095 - raw) / 100f), "\u00b0/s", now);
        }
    }

    private void blinker(int side, int raw, long now, Sink sink) {
        if (raw > 1) { litAt[side] = -1; sink.unavailable(IDS[side], now); return; }
        if (raw == 1) litAt[side] = now;
        sink.signal(IDS[side], Boolean.valueOf(litAt[side] >= 0 && now - litAt[side] < BLINK_HOLD_MS), "", now);
    }

    private static void state(String id, int raw, long now, Sink sink) {
        // Only 0 and 1 were seen on the vehicle.
        if (raw > 1) sink.unavailable(id, now);
        else sink.signal(id, Boolean.valueOf(raw == 1), "", now);
    }
}
