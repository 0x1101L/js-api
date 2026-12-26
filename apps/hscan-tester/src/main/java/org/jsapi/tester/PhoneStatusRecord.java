package org.jsapi.tester;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;

/** Rows of the phone-status screen and its status-only file. No Android types. */
final class PhoneStatusRecord {
    /** Section, signal id, label. */
    private static final String[][] ITEMS = {
        {"휴대전화", "hfp.connection", "수신 경로"},
        {"휴대전화", "phone.connected", "휴대전화 연결"},
        {"휴대전화", "phone.battery_level", "배터리 (0~5단계)"},
        {"휴대전화", "phone.signal_level", "신호 (0~5단계)"},
        {"휴대전화", "phone.carrier", "통신사"},
        {"JS 배터리 (시험값)", "hscan.connection", "차량 신호 수신 경로"},
        {"JS 배터리 (시험값)", "electrical.battery_soc", "충전량"},
        {"JS 배터리 (시험값)", "experimental.battery_current", "전류 (양수가 충전)"},
        {"JS 배터리 (시험값)", "experimental.battery_temperature", "온도"},
        {"스위치와 주행", "body.turn_signal.left", "왼쪽 방향지시등"},
        {"스위치와 주행", "body.turn_signal.right", "오른쪽 방향지시등"},
        {"스위치와 주행", "body.parking_brake", "주차 브레이크"},
        {"스위치와 주행", "driver.brake_pedal", "브레이크 페달"},
        {"스위치와 주행", "vehicle.odometer", "주행거리"},
        {"스위치와 주행", "chassis.yaw_rate", "회전 속도 (yaw, 왼쪽이 음수)"},
    };

    private PhoneStatusRecord() { }

    static List<String> ids() {
        List<String> ids = new ArrayList<String>();
        for (String[] item : ITEMS) ids.add(item[1]);
        return Collections.unmodifiableList(ids);
    }

    /** Screen text with values. Both clocks are read at the same instant; readings use the elapsed clock. */
    static String screen(Map<String, SignalReading<?>> readings, long elapsedNow, long wallNow) {
        java.text.SimpleDateFormat time = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US);
        StringBuilder out = new StringBuilder();
        String section = null;
        for (String[] item : ITEMS) {
            if (!item[0].equals(section)) {
                section = item[0];
                out.append(out.length() == 0 ? "" : "\n").append("[").append(section).append("]\n");
            }
            SignalReading<?> reading = readings.get(item[1]);
            out.append(item[2]).append(": ").append(value(reading)).append(" · ").append(state(reading));
            if (reading != null && reading.getReceivedAtMillis() > 0) {
                long age = Math.max(0, elapsedNow - reading.getReceivedAtMillis());
                out.append(" · 마지막 수신 ").append(time.format(new java.util.Date(wallNow - age)))
                        .append(" (").append(age / 1000).append("초 전)");
            } else out.append(" · 수신 기록 없음");
            out.append('\n');
        }
        return out.toString();
    }

    private static String value(SignalReading<?> reading) {
        if (reading == null || !reading.isAvailable() || reading.getValue() == null) return "-";
        Object value = reading.getValue();
        if (value instanceof Boolean) return ((Boolean) value).booleanValue() ? "예" : "아니오";
        String text = value instanceof Float || value instanceof Double
                ? String.format(java.util.Locale.US, "%.1f", ((Number) value).doubleValue()) : String.valueOf(value);
        String unit = reading.getUnit();
        return unit == null || unit.length() == 0 ? text : text + " " + unit;
    }

    private static String state(SignalReading<?> reading) {
        SignalState state = reading == null ? SignalState.NOT_RECEIVED : reading.getState();
        String text;
        switch (state) {
            case AVAILABLE: text = "정상"; break;
            case NOT_RECEIVED: text = "미수신"; break;
            case STALE: text = "오래됨"; break;
            case UNSUPPORTED: text = "지원 안 함"; break;
            case PERMISSION_DENIED: text = "권한 없음"; break;
            case CLOSED: text = "닫힘"; break;
            default: text = "오류"; break;
        }
        String code = reading == null ? null : code(reading.getErrorCode());
        return code == null || code.equals(state.name()) ? text : text + " " + code;
    }

    /** Status only: no value, raw value or unit, so a carrier name or odometer cannot reach the file. */
    static String json(Map<String, SignalReading<?>> readings, long elapsedNow, String mode, String commit) {
        StringBuilder out = new StringBuilder(2048);
        out.append("{\n  \"format\":\"js-api-phone-status-v1\",\n")
                .append("  \"value_policy\":\"status-only: no values, raw data, VIN, GPS or phone number\",\n")
                .append("  \"commit\":").append(quote(commit != null && commit.matches("[0-9a-f]{40}(-dirty)?") ? commit : null))
                .append(",\n  \"session_mode\":").append(quote(code(mode))).append(",\n  \"signals\":[");
        String separator = "\n";
        for (String id : ids()) {
            SignalReading<?> reading = readings.get(id);
            SignalState state = reading == null ? SignalState.NOT_RECEIVED : reading.getState();
            long at = reading == null ? 0 : reading.getReceivedAtMillis();
            out.append(separator).append("    {\"id\":").append(quote(id))
                    .append(",\"state\":").append(quote(state.name()))
                    .append(",\"error\":").append(quote(reading == null ? null : code(reading.getErrorCode())))
                    .append(",\"trial\":").append(reading != null && "EXPERIMENTAL".equals(reading.getDetail()))
                    .append(",\"age_ms\":").append(at > 0 ? String.valueOf(Math.max(0, elapsedNow - at)) : "null")
                    .append('}');
            separator = ",\n";
        }
        return out.append("\n  ]\n}\n").toString();
    }

    /** Only fixed codes pass; other text could carry data. */
    private static String code(String code) {
        return code == null ? null : code.matches("[A-Z0-9_]{1,40}") ? code : "OTHER";
    }

    private static String quote(String fixed) { return fixed == null ? "null" : "\"" + fixed + "\""; }
}
