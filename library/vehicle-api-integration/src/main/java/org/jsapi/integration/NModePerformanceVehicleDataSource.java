package org.jsapi.integration;

import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;
import org.jsapi.nmode.PerformanceInput;

/** N-mode decoder integration point; no OEM callback producer exists in this prototype. */
public final class NModePerformanceVehicleDataSource extends BaseVehicleDataSource {
    static final String RPM = "nmode.rpm_named_input";
    static final String TQI = "nmode.tqi_input";
    static final String TQI_ACOR = "nmode.tqi_acor_input";
    static final String AMP_CAN = "nmode.amp_can_input";
    static final String BOOST_INPUT = "nmode.boost_pressure_input";
    static final String MULTIPLIER = "nmode.multiplier_code";
    static final String TORQUE_STANDARD = "nmode.torque_standard_update";
    private volatile SignalReading<?> rpm;
    private volatile SignalReading<?> tqi;
    private volatile SignalReading<?> tqiAcor;
    private volatile SignalReading<?> ampCan;
    private volatile SignalReading<?> boost;
    private volatile SignalReading<?> multiplier;
    private volatile SignalReading<?> torqueStandard;

    public NModePerformanceVehicleDataSource() {
        super("nmode-performance", new String[] { RPM, TQI, TQI_ACOR, AMP_CAN,
                BOOST_INPUT, MULTIPLIER, TORQUE_STANDARD });
    }

    public void start() {
        setStatus(SourceStatus.State.UNAVAILABLE, "NO_EVENT_PRODUCER",
                "Decoder is integrated, but no OEM event listener supplies byte arrays.");
    }

    /** Future OEM callback owners can submit one received array without inventing a data source. */
    public void acceptCallbackInput(byte[] bytes, long receivedAtMillis) {
        PerformanceInput input = PerformanceInput.decode(bytes);
        long at = receivedAtMillis > 0 ? receivedAtMillis : System.currentTimeMillis();
        rpm = value(RPM, Float.valueOf(input.rpmNamedValue), null, at);
        tqi = value(TQI, Float.valueOf(input.tqi), "application input; unit unverified", at);
        tqiAcor = value(TQI_ACOR, Float.valueOf(input.tqiAcor), "application input; unit unverified", at);
        ampCan = value(AMP_CAN, Float.valueOf(input.ampCan), "application input; unit unverified", at);
        boost = value(BOOST_INPUT, Float.valueOf(input.boostPressureInput),
                "application input; unit unverified", at);
        multiplier = value(MULTIPLIER, Integer.valueOf(input.multiplierCode), null, at);
        torqueStandard = input.hasTorqueStandardUpdate
                ? value(TORQUE_STANDARD, Float.valueOf(input.torqueStandardUpdate),
                        "conditional application input; unit unverified", at)
                : state(TORQUE_STANDARD, SignalState.NOT_RECEIVED, "NO_UPDATE_IN_CALLBACK",
                        "This array did not contain a torque-standard update.");
        markReady("A caller supplied an N-mode callback array; source producer remains external.");
    }

    public SignalReading<?> readSignal(String signalId) {
        if (!supports(signalId)) return unsupported(signalId);
        SignalReading<?> value = signalId.equals(RPM) ? rpm
                : signalId.equals(TQI) ? tqi : signalId.equals(TQI_ACOR) ? tqiAcor
                : signalId.equals(AMP_CAN) ? ampCan : signalId.equals(BOOST_INPUT) ? boost
                : signalId.equals(MULTIPLIER) ? multiplier : torqueStandard;
        return value != null ? value : state(signalId, SignalState.NOT_RECEIVED,
                "NO_EVENT_PRODUCER", "No N-mode input callback has been connected.");
    }

    public void close() { setStatus(SourceStatus.State.CLOSED, null, null); }

    private SignalReading<?> value(String signalId, Object value, String unit, long at) {
        SignalReading<?> reading = SignalReading.available(signalId, value, null, unit,
                getSourceId(), at);
        publish(reading);
        return reading;
    }
}
