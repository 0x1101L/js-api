package org.jsapi.nmode;

/**
 * Input candidates retained from an older app analysis; HMD5 payload semantics are unverified.
 * Values are application inputs, not calibrated vehicle measurements.
 */
public final class PerformanceInput {
    public final float rpmNamedValue;
    public final float tqi;
    public final float tqiAcor;
    public final float ampCan;
    public final float boostPressureInput;
    public final int multiplierCode;
    public final boolean hasTorqueStandardUpdate;
    public final float torqueStandardUpdate;

    private PerformanceInput(float rpmNamedValue, float tqi, float tqiAcor,
            float ampCan, float boostPressureInput, int multiplierCode,
            boolean hasTorqueStandardUpdate, float torqueStandardUpdate) {
        this.rpmNamedValue = rpmNamedValue;
        this.tqi = tqi;
        this.tqiAcor = tqiAcor;
        this.ampCan = ampCan;
        this.boostPressureInput = boostPressureInput;
        this.multiplierCode = multiplierCode;
        this.hasTorqueStandardUpdate = hasTorqueStandardUpdate;
        this.torqueStandardUpdate = torqueStandardUpdate;
    }

    /**
     * Decode a received callback array. This does not register a listener,
     * check ignition state, retain a previous value, or calculate output.
     * The caller must distinguish stale, absent, and newly received data.
     *
     * @throws IllegalArgumentException if the array is null or shorter than eight bytes
     */
    public static PerformanceInput decode(byte[] data) {
        if (data == null || data.length < 8) {
            throw new IllegalArgumentException("N mode input must contain at least 8 bytes");
        }
        int b0 = data[0] & 0xff;
        int b1 = data[1] & 0xff;
        int b2 = data[2] & 0xff;
        int b3 = data[3] & 0xff;
        int b4 = data[4] & 0xff;
        int b5 = data[5] & 0xff;
        int b6 = data[6] & 0xff;
        int b7 = data[7] & 0xff;
        int multiplier = b4 & 3;
        int ampRaw = (b4 >>> 2) & 31;
        int pressureRaw = (b5 << 4) | (b6 >>> 4);
        int torqueRaw = ((b6 & 15) << 2) | (b7 >>> 6);
        boolean validTorque = multiplier == 3;
        return new PerformanceInput(
                (float) (((b1 << 8) | b2) * 0.25d),
                (float) (b3 * 0.390625d),
                (float) (b0 * 0.390625d),
                (float) (ampRaw * 10.731613d + 458.98d),
                (float) (pressureRaw * 1.322d),
                multiplier,
                validTorque,
                validTorque ? (float) (torqueRaw * 10) : 0.0f);
    }
}
