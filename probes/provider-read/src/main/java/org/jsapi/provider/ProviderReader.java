package org.jsapi.provider;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** An explicitly called, bounded read-only query. Construction never contacts a provider. */
public final class ProviderReader {
    public static final String VEHICLE_INFO = "content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/vehicle_info";
    public static final String CAN_IDS = "content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/can_id";
    public static final String DIAGNOSTIC_INFO = "content://com.hkmc.telematics.service.util.db.DiagnosisProvider/diag_info";
    public static final String BREAKDOWN = "content://com.hkmc.telematics.service.util.db.DiagnosisProvider/breakdown";
    public static final String ADDITIONAL_INFO = "content://com.hkmc.telematics.service.util.db/additional_info";
    public static final String VALET_STATS = "content://com.hkmc.telematics.service.valetmode.db.ValetModeDB/valet";
    private static final String[] VALET_COLUMNS = {
        "valet_mode", "start_time", "engine_off_time", "acc_off_time", "driving_time",
        "mileage_time", "idle_time", "top_speed_value", "driving_distance"
    };
    private static final String[] ALLOWED_URIS = {
        ADDITIONAL_INFO,
        VALET_STATS,
        "content://com.hkmc.telematics.service.util.db.ACNInfoDB/acninfo",
        BREAKDOWN,
        DIAGNOSTIC_INFO,
        "content://com.hkmc.telematics.service.util.db.DtcListProvider/dtc_list",
        "content://com.hkmc.telematics.service.util.db.HEVVehicleSettingProvider/dtc_info",
        "content://com.hkmc.telematics.service.util.db.HEVVehicleSettingProvider/service_info",
        "content://com.hkmc.telematics.service.util.db.KMAServiceHistoryDB/serviceHistory",
        "content://com.hkmc.telematics.service.util.db.KMAServiceHistoryDB/setting",
        "content://com.hkmc.telematics.service.util.db.TrafficInfoDB/trafficinfo",
        "content://com.hkmc.telematics.service.util.db.VCRMSettingProvider/vcrm_info",
        CAN_IDS,
        "content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/dtc_info",
        "content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/ein_info",
        "content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/man_info",
        "content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/mof_info",
        "content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/preload_app_info",
        "content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/prov_info",
        "content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/prov_msg_info",
        "content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/road_grip_config",
        "content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/road_grip_info",
        "content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/service_info",
        "content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/time_info",
        "content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/tmu_info",
        VEHICLE_INFO,
        "content://com.hkmc.telematics.service.util.db.ev.EVVehicleSettingProvider/dtc_info",
        "content://com.hkmc.telematics.service.util.db.ev.EVVehicleSettingProvider/service_info"
    };
    public static final int MAX_ROWS = 50;
    public static final int MAX_COLUMNS = 64;

    public enum Status { OK, EMPTY, NULL_CURSOR, DENIED, INVALID_URI, ERROR }

    public interface Source {
        Rows query(String uri) throws Exception;
    }
    public interface Rows {
        String[] columns() throws Exception;
        boolean next() throws Exception;
        String value(int index) throws Exception;
        void close() throws Exception;
    }
    public static final class Result {
        public final Status status;
        public final List<Map<String, String>> rows;
        public final boolean truncated;
        /** The query/read failure, or the close failure when no earlier failure occurred. */
        public final Exception cause;
        /** Cursor cleanup failure, retained separately if query/read also failed. */
        public final Exception closeFailure;
        private Result(Status status, List<Map<String, String>> rows, boolean truncated,
                Exception cause, Exception closeFailure) {
            this.status = status;
            this.rows = Collections.unmodifiableList(new ArrayList<Map<String, String>>(rows));
            this.truncated = truncated;
            this.cause = cause;
            this.closeFailure = closeFailure;
        }
    }

    private final Source source;
    public ProviderReader(Source source) {
        if (source == null) throw new IllegalArgumentException("source is required");
        this.source = source;
    }
    public static boolean isAllowed(String uri) {
        for (String allowed : ALLOWED_URIS) {
            if (allowed.equals(uri)) return true;
        }
        return false;
    }
    public static List<String> candidateUris() {
        List<String> result = new ArrayList<String>();
        for (String uri : ALLOWED_URIS) result.add(uri);
        return Collections.unmodifiableList(result);
    }
    /** Null means the provider's usual projection; the valet projection is a defensive copy. */
    public static String[] projectionFor(String uri) {
        return VALET_STATS.equals(uri) ? VALET_COLUMNS.clone() : null;
    }
    public Result query(String uri) {
        List<Map<String, String>> values = new ArrayList<Map<String, String>>();
        if (!isAllowed(uri)) return new Result(Status.INVALID_URI, values, false, null, null);
        Rows cursor = null;
        Status status = Status.ERROR;
        boolean truncated = false;
        Exception failure = null;
        Exception closeFailure = null;
        try {
            cursor = source.query(uri);
            if (cursor == null) {
                status = Status.NULL_CURSOR;
            } else {
                String[] columns = cursor.columns();
                if (columns == null || columns.length > MAX_COLUMNS) throw new IllegalStateException("invalid columns");
                if (VALET_STATS.equals(uri)) {
                    if (columns.length != VALET_COLUMNS.length) throw new IllegalStateException("unexpected valet projection");
                    for (int i = 0; i < columns.length; i++) {
                        if (!VALET_COLUMNS[i].equals(columns[i])) throw new IllegalStateException("unexpected valet column");
                    }
                }
                for (int i = 0; i < columns.length; i++) {
                    if (columns[i] == null) throw new IllegalStateException("null column");
                    for (int j = 0; j < i; j++) if (columns[i].equals(columns[j])) throw new IllegalStateException("duplicate column");
                }
                while (cursor.next()) {
                    if (values.size() == MAX_ROWS) { truncated = true; break; }
                    Map<String, String> row = new LinkedHashMap<String, String>();
                    for (int i = 0; i < columns.length; i++) row.put(columns[i], cursor.value(i));
                    values.add(Collections.unmodifiableMap(row));
                }
                status = values.isEmpty() ? Status.EMPTY : Status.OK;
            }
        } catch (SecurityException e) {
            status = Status.DENIED;
            failure = e;
            values.clear();
            truncated = false;
        } catch (Exception e) {
            status = Status.ERROR;
            failure = e;
            values.clear();
            truncated = false;
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception e) {
                    status = Status.ERROR;
                    if (failure == null) failure = e;
                    closeFailure = e;
                    values.clear();
                    truncated = false;
                }
            }
        }
        return new Result(status, values, truncated, failure, closeFailure);
    }
}
