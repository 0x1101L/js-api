package org.jsapi.tester;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;

public final class FieldRecordHostTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        check(FieldRecord.validStep("GEAR_R_1") && !FieldRecord.validStep("free text") && !FieldRecord.validStep(null)
                && !FieldRecord.validStep(""), "step names");
        check("GEAR_R".equals(FieldRecord.marker("GEAR_R")) && "OTHER".equals(FieldRecord.marker("DOOR_OPEN"))
                && "STEADY_SPEED".equals(FieldRecord.marker("DRIVE")), "trace markers");
        Map<String, SignalReading<?>> readings = new LinkedHashMap<String, SignalReading<?>>();
        readings.put("hscan.connection", SignalReading.available("hscan.connection", Boolean.TRUE, Boolean.TRUE, null, "transport", 5));
        readings.put("micom.connection", SignalReading.unavailable("micom.connection", "transport", 5,
                SignalState.PERMISSION_DENIED, "PERMISSION_DENIED", null));
        readings.put("vehicle.speed", SignalReading.available("vehicle.speed", 63.5f, 63.5f, "km/h", "hscan", 5));
        readings.put("transmission.gear", SignalReading.unavailable("transmission.gear", "hscan", 0,
                SignalState.NOT_RECEIVED, null, null));
        List<String> ids = Arrays.asList("hscan.connection", "micom.connection", "transmission.gear", "vehicle.speed");
        String line = FieldRecord.summary(9, "IDLE", "RECORDING", 100, 0, 1, ids, readings);
        check(("FIELD v=1 t=9 step=IDLE trace=RECORDING bytes=100 dropped=0 files=1 hscan=OK nmode=UNSUPPORTED"
                + " micom=PERMISSION_DENIED ignition=UNSUPPORTED pgs=UNSUPPORTED dct=UNSUPPORTED available=1/2").equals(line), line);
        check(!line.contains("63.5"), "values stay out of the system log");
        System.out.println("FieldRecordHostTest: 1 passed");
    }
}
