# js-api

[English](README.md)

Android 앱이 현대 헤드유닛의 차량 데이터를 **하나의 공통 인터페이스**로 읽을 수 있게 하는 라이브러리와 시험 도구입니다. 첫 대상은 벨로스터 JS·PD·JSN 헤드유닛(Android 4.2.2 / API 17, Java 7)입니다. 앱이 세션을 열 때 차종을 지정하면 해당 프로필의 디코더가 선택되고, 어떤 차량이든 같은 신호 ID·단위·상태로 값이 전달됩니다.

> **상태: 프로토타입.** 디코더와 세션 계층은 API 17 스텁과 합성 입력으로 호스트 JVM에서 검증했습니다. 실제 헤드유닛의 접근 권한과 신호 수신은 **아직 확인하지 않았습니다.** 레퍼런스의 지원 표에서 달리 밝히기 전까지 모든 신호는 후보로 취급하세요.

## 할 수 있는 일

| 기능 | 내용 |
|---|---|
| 시작할 때 차종 선택 | `JsApi.open(context, VehicleType.JS_KR \| PD_KR \| JSN_KR, settings)` |
| 신호 조회·구독 | `getSignal(id)` / `subscribeSignal(id, listener)`가 값·단위·출처·수신 시각·상태를 담은 `SignalReading<T>`를 반환 |
| 정직한 데이터 상태 | 유효하지 않으면 `value = null`과 상태(`NOT_RECEIVED`, `STALE`, `UNSUPPORTED`, `PERMISSION_DENIED`, `ERROR`)를 함께 전달합니다. 유효한 `0`·`false`와 "데이터 없음"을 혼동하지 않습니다 |
| 플러그인 상태 | 모든 차종에 공통인 상태 API(`getStatus()`, `subscribeStatus()`). 기기가 선택한 프로필과 맞지 않으면 `LIMITED` 모드 |
| 신호별 복수 출처 | HSCAN 값이 유효하면 우선하고, 없으면 다른 출처의 최신 유효값을 쓰며, HSCAN이 돌아오면 다시 HSCAN을 씁니다 |
| 단위 변환 | km/h↔mph, km↔mi, °C↔°F, psi/bar↔kPa, N·m↔kgf·m/lb·ft, PS↔hp/kW, km/L↔L/100km/mpg. 실행 중 단위를 바꿔도 원래 수신 시각을 유지합니다 |
| 디버깅용 원시 데이터 | `getRawSnapshot()`이 출처·종류별 최신 원시 입력을 반환하고 `subscribeRaw()`로 원시 이벤트를 받습니다. 테스터 앱에서 스냅샷을 JSON으로 저장할 수 있습니다 |
| Real/Fake 어댑터 | 같은 API를 호스트와 앱 개발 환경의 Fake·Replay 데이터로도 실행합니다 |

플러그인 프로필에 정의된 신호: `vehicle.speed`, `vehicle.ignition`, `vehicle.display_restriction`, `vehicle.wheel_speed.{fl,fr,rl,rr}`, `vehicle.acceleration.{longitudinal,lateral}`, `engine.{rpm,throttle,torque,power,boost,oil_temperature,coolant_temperature,intake_temperature}`, `transmission.{gear,selector}`, `tire.pressure.{fl,fr,rl,rr}`, `cluster.{range,average_fuel_economy}`, `vehicle.rear_view`, `environment.ambient_temperature`, 배터리·가속 페달·조향·자세 제어 상태, JS의 `drive.mode`와 방향지시등·주차 브레이크·브레이크 밟음·누적거리·회전 속도, 그리고 입력별 연결 상태(`*.connection`). 차종별 목록은 [API 레퍼런스](docs/vehicle_plugin_reference.md#프로필별-신호-목록)에 있습니다. 목록은 라이브러리의 후보이며 실차 수신을 뜻하지 않습니다.

**아직 범위 밖:** 차량 제어 명령, 플러그인 API의 미디어(Bluetooth/AVRCP), 여러 앱이 세션 하나를 나눠 쓰는 기능. Dashboard는 이 JAR를 앱 안에 넣고 Dashboard 프로젝트의 어댑터로 연결합니다. JS DCT 온도 요청(기본 꺼짐), 변속기 종류, 시험 연비, 후방 카메라 화면, 휴대전화 배터리·통신 신호 단계(`phone.*`)는 구현했으나 호스트에서만 확인했습니다.

## 사용 예

```java
VehicleSession.Settings settings = VehicleSession.Settings.profileDefaults(false);
VehicleSession session = JsApi.open(context, VehicleType.JS_KR, settings);

Subscription speed = session.subscribeSignal("vehicle.speed", new VehicleSession.SignalListener() {
    public void onSignal(SignalReading<?> reading) {
        if (reading.isAvailable()) show(((Number) reading.getValue()).doubleValue());
        else showPlaceholder(reading.getState());
    }
});

speed.close();
session.close();
```

## 저장소 구조

```text
js-api/
├── docs/        개발자 문서: 연동 가이드, API 레퍼런스, 테스터 디버깅
├── library/
│   ├── vehicle-api-core/          공통 API, 세션, 단위, Fake 어댑터
│   └── vehicle-api-integration/   차종 프로필, 디코더, 데이터 소스 연결, SDK 빌드
├── apps/
│   ├── hscan-tester/              진단 앱: 소스·신호 상태, 원시 스냅샷 내보내기,
│   │                              프레임 기록
│   └── hscan-tester-consumer/     테스터 서비스에 연결하는 샘플 앱
├── probes/      데이터 경로별 조사 모듈
│                (hscan-read, hscan-mux-read, micom-read, provider-read, provider-observe,
│                 hscan-diagnostic-broadcast, nmode-performance, tappservice-read)
├── scripts/     호스트 검사(checks.py), 실차 확인 안내(field_session.py), 펌웨어 분석 보조 스크립트
├── handoff/     실차 시험용으로 공개한 서명 APK
└── settings.gradle   모듈 목록 (현재 빌드는 셸 스크립트로 실행)
```

모든 모듈은 표준 Android 소스 구조를 따릅니다: `src/main/java`, 시험이 있으면 `src/test`, 필요하면 패키징하지 않는 OEM 클래스 스텁용 `src/compileOnly`. `src/main/AndroidManifest.xml`은 APK를 만드는 모듈(`apps/*`, `probes/hscan-read`, `probes/micom-read`)에만 있습니다. 각 모듈은 자기 `check.sh`로 검사하고, 있으면 `build.sh`로 빌드합니다. `hscan-tester-consumer`는 `apps/hscan-tester/build.sh`가 함께 빌드·검사합니다.

## 빌드와 검사

필요한 것: JDK 17(`-source 7 -target 7`로 컴파일), Android API 17 `android.jar`, APK 패키징용 Android build-tools. 스크립트는 `JAVA_17_HOME`, `ANDROID_17_JAR` 환경 변수로 위치를 받습니다.

```sh
# 앱 개발자용 플러그인 JAR (API 17 / Java 7)
sh library/vehicle-api-integration/build-sdk.sh build/artifacts/js-api-plugin-api17.jar --plugin-only

# 전체 호스트 검사: API 17 컴파일, 디코더 재생, 세션·Fake 테스트, APK 패키징·서명
python3 scripts/checks.py host --output build/results/host-check.json
```

호스트 검사는 컴파일, 디코더, 세션 로직을 확인합니다. Android 런타임 동작, OEM 권한, 실차 값은 증명하지 않습니다.

## 문서

- [앱 연동 가이드](docs/vehicle_plugin_integration.md) — JAR 빌드, 세션 열기, 구독, 단위 변경, 종료
- [API 레퍼런스](docs/vehicle_plugin_reference.md) — 타입·메서드, `null`과 상태의 의미, 스레드 조건
- [테스터 디버깅 가이드](docs/vehicle_plugin_debugging.md) — 테스터 실행, 원시 스냅샷 내보내기, JSON 읽기

각 문서는 계약에 포함된 내용과 호스트·Android·실차에서 확인한 범위를 구분해 표시합니다.

## 안전

라이브러리는 읽기 전용이며 차량 제어 명령을 보내지 않습니다. 실차 시험은 사용자가 자신의 기기와 ADB로 직접 수행하며, 이 저장소의 어떤 코드도 스스로 차량에 연결하지 않습니다.

## 서드파티 코드

텔레메트리 디코더는 MIT 라이선스의 Dashboard 프로젝트에서 이식했습니다. `library/vehicle-api-integration/src/main/java/org/jsapi/integration/telemetry/DASHBOARD_LICENSE.txt`를 참고하세요. 이 저장소 자체의 라이선스는 아직 정하지 않았습니다.
