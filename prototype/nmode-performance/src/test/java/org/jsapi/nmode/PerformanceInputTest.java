package org.jsapi.nmode;

public final class PerformanceInputTest {
    private static void near(float expected, float actual) {
        if (Math.abs(expected - actual) > 0.002f) {
            throw new AssertionError("expected " + expected + " got " + actual);
        }
    }

    private static void expectInvalid(byte[] data) {
        try {
            PerformanceInput.decode(data);
            throw new AssertionError("invalid data accepted");
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }

    public static void main(String[] args) {
        expectInvalid(null);
        expectInvalid(new byte[7]);
        PerformanceInput zero = PerformanceInput.decode(new byte[8]);
        near(0f, zero.rpmNamedValue);
        near(458.98f, zero.ampCan);
        if (zero.hasTorqueStandardUpdate) throw new AssertionError("zero multiplier");

        byte[] all = new byte[] {(byte) 0xff, (byte) 0xff, (byte) 0xff,
                (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff};
        PerformanceInput maximum = PerformanceInput.decode(all);
        near(16383.75f, maximum.rpmNamedValue);
        near(99.609375f, maximum.tqi);
        near(99.609375f, maximum.tqiAcor);
        near(791.6600f, maximum.ampCan);
        near(5413.59f, maximum.boostPressureInput);
        if (!maximum.hasTorqueStandardUpdate || maximum.multiplierCode != 3) {
            throw new AssertionError("expected torque update");
        }
        near(630f, maximum.torqueStandardUpdate);

        all[4] = (byte) 0xfe;
        PerformanceInput ignored = PerformanceInput.decode(all);
        if (ignored.hasTorqueStandardUpdate || ignored.multiplierCode != 2) {
            throw new AssertionError("non-update must not appear valid");
        }
        near(0f, ignored.torqueStandardUpdate);
        PerformanceInput.decode(new byte[9]);

        byte[] mixed = new byte[] {(byte) 0x80, 0x12, 0x34, 0x40,
                0x57, (byte) 0xa5, (byte) 0xc9, (byte) 0x80};
        PerformanceInput decoded = PerformanceInput.decode(mixed);
        near(1165f, decoded.rpmNamedValue);
        near(25f, decoded.tqi);
        near(50f, decoded.tqiAcor);
        near(684.3439f, decoded.ampCan);
        near(3505.944f, decoded.boostPressureInput);
        near(380f, decoded.torqueStandardUpdate);
        if (!decoded.hasTorqueStandardUpdate) throw new AssertionError("mixed update");
        System.out.println("N mode input decoding: boundary and mixed-bit checks passed");
    }
}
