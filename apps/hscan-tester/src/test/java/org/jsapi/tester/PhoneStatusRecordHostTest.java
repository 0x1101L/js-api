package org.jsapi.tester;

import java.util.LinkedHashMap;
import java.util.Map;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.integration.plugin.JsApi;

public final class PhoneStatusRecordHostTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void put(Map<String, SignalReading<?>> all, SignalReading<?> reading) {
        all.put(reading.getSignalId(), reading);
    }

    public static void main(String[] args) {
        Map<String, SignalReading<?>> all = new LinkedHashMap<String, SignalReading<?>>();
        put(all, SignalReading.available("phone.connected", Boolean.TRUE, 2, null, "phone", 7000));
        put(all, SignalReading.available("phone.battery_level", 4, 4, null, "phone", 7000));
        put(all, SignalReading.available("phone.carrier", "SecretTel", "SecretTel", null, "phone", 7000));
        put(all, SignalReading.available("vehicle.odometer", 54321.5f, 543215, "km", "hscan", 9000));
        put(all, SignalReading.state("electrical.battery_soc", 55f, 55, "%", "hscan", 9000,
                SignalState.AVAILABLE, null, JsApi.DETAIL_EXPERIMENTAL));
        put(all, SignalReading.state("chassis.yaw_rate", null, 98765, "°/s", "hscan", 4000, SignalState.STALE, null, null));
        put(all, SignalReading.unavailable("hfp.connection", "transport", 5000,
                SignalState.PERMISSION_DENIED, "PERMISSION_DENIED", null));
        put(all, SignalReading.unavailable("driver.brake_pedal", "hscan", 5000, SignalState.ERROR, "free text 010-1234", null));

        String screen = PhoneStatusRecord.screen(all, 10000, 100000);
        check(screen.contains("휴대전화 연결: 예 · 정상 · 마지막 수신 ") && screen.contains("(3초 전)"), screen);
        check(screen.contains("통신사: SecretTel · 정상"), screen);
        check(screen.contains("주행거리: 54321.5 km · 정상"), screen);
        check(screen.contains("수신 경로: - · 권한 없음 ·"), screen);
        check(screen.contains("회전 속도 (yaw, 왼쪽이 음수): - · 오래됨") && screen.contains("(6초 전)"), screen);
        check(screen.contains("주차 브레이크: - · 미수신 · 수신 기록 없음"), screen);

        String json = PhoneStatusRecord.json(all, 10000, "NORMAL", "bad commit");
        for (String secret : new String[] {"SecretTel", "54321", "543215", "98765", "55", "010", "free", "bad commit", "km"}) {
            check(!json.contains(secret), "value leaked: " + secret);
        }
        check(json.contains("{\"id\":\"phone.carrier\",\"state\":\"AVAILABLE\",\"error\":null,\"trial\":false,\"age_ms\":3000}"), json);
        check(json.contains("\"id\":\"electrical.battery_soc\",\"state\":\"AVAILABLE\",\"error\":null,\"trial\":true"), json);
        check(json.contains("\"id\":\"driver.brake_pedal\",\"state\":\"ERROR\",\"error\":\"OTHER\""), json);
        check(json.contains("\"id\":\"body.parking_brake\",\"state\":\"NOT_RECEIVED\",\"error\":null,\"trial\":false,\"age_ms\":null"), json);
        System.out.println("PhoneStatusRecordHostTest: 1 passed");
    }
}
