# 공개 차량 데이터 플러그인 전환 계획

2026-12-08 (KST) · 상태: **계획. 구현 전.** 이 문서는 구현이나 실차 동작의 증거가 아니다.

## 입력과 기준

- 어댑터 참고 자료: [engine_adapter_reference.md](../../dashboard/js/@memory/12_logic/engine_adapter_reference.md)
- Dashboard 엔진 분리 계획: [plan_2026-12-08_engine_app_studio_split.md](../../dashboard/js/@memory/11_plan/plan_2026-12-08_engine_app_studio_split.md)
- 이식 원본: `dashboard/js` `dev` `78edc0b`의 `apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/`. 차량별 디코더가 `js/`, `pd/`, `jsn/`으로 나뉘어 있다.
- 대조 원본: `dashboard/jsn` `a04c469`, `dashboard/pd-1` `a9bd023`
- 재사용할 기존 코드: `prototype/vehicle-api-core/`

## 목표

여러 차량을 지원하는 **오픈소스 읽기 라이브러리**를 만든다. 앱은 차종을 몰라도 같은 API로 차량 데이터를 받는다. 첫 지원 대상은 `js_kr`, `pd_kr`, `jsn_kr`이고 첫 사용자는 Dashboard다.

이 계획은 기존 [프로젝트 목표](../10_specification/project_goal.md)의 "JS 전용, 최대한 많은 API 조사"와 범위가 다르다. 기존 저장소는 비공개 조사 저장소로 남기고, 검증 가능한 수신 경로만 새 공개 저장소에 담는다.

## 결론

| 항목 | 결정 |
|---|---|
| 배포 형태 | 앱에 넣는 JAR 라이브러리 (API 17, Java 7). Binder 서비스는 1차 범위 밖 |
| 구조 | 공통 core + 공통 transport + 차량별 profile |
| 공개 API | 차종과 무관하게 같다. 차이는 지원 신호 목록으로 알린다 |
| 신호 이름 | 출처를 넣지 않는다 (`vehicle.speed`). 신호마다 단위는 하나 |
| 해석·계산 | profile이 담당한다. 출력·토크·부스트는 `derived`로 표시 |
| 전달 | 수신 즉시 push. 시각은 `elapsedRealtime()` |
| 만료 | profile의 기본 정책으로 라이브러리가 `STALE` 판정. 표시 방법은 앱이 정한다 |
| 명령·송신 | 1차는 읽기 전용. 능동 요청은 기본 꺼짐 |
| 미디어 | 1차 범위 밖. Dashboard가 기존 경로를 유지한다 |
| 기록·그래프 | 앱(엔진)이 보관한다 |
| 의존 방향 | 앱 → 라이브러리. 라이브러리는 Dashboard·엔진 타입을 모른다 |

### 확정이 필요한 항목

아래는 이 문서의 권장안으로 작업하되 1단계가 끝나기 전에 확정한다.

1. **신호 이름·단위의 원본.** 참고 자료는 "규격은 엔진이 정한다"고 했다. 권장: 차량 신호의 이름·단위는 이 라이브러리의 목록을 원본으로 하고 엔진이 같은 문자열을 쓴다. 어댑터 인터페이스의 모양은 엔진이 정한다. 공개 라이브러리의 이름이 한 앱에 묶이지 않게 하기 위해서다. Dashboard 쪽 합의가 필요하다.
2. **계산 위치.** 참고 자료의 제안은 "앱 어댑터"다. 권장: 라이브러리. 계산 입력이 차량별 원시 바이트라서 앱에 두면 앱이 차종을 알아야 한다.
3. **DCT 온도.** 현재 Dashboard의 `JsDctClient`는 JS에서 TCU에 읽기 요청(`22 01 A4`)을 **송신**한다. 권장: `Options`로 명시적으로 켠 앱만 사용. 1차 공개에서 빼는 선택도 가능하다.
4. **공개 저장소 이름.** 여러 차를 지원하므로 `js-api`, `org.jsapi`는 바꾸는 것이 좋다.

## 구조

```text
앱 (Dashboard, 다른 앱)
  │  VehicleSession: capabilities, subscribe, read, status
core       수명, 점화, 재시도, 전달, 만료, 설정
  ├─ transport   hscan_mux, MICOM 속도, N모드, BCM 점화, PGS
  └─ profile     js_kr, pd_kr, jsn_kr  (판별, 신호 목록, 해석, 만료 정책)
fake       profile 목록 기반의 가짜·재생 데이터
```

```java
public interface VehicleProfile {
    String id();                          // "js_kr"
    boolean matches(BuildInfo build);     // product, incremental, SDK
    List<SignalInfo> signals();           // 단위, 형식, 만료, 검증 수준
    Set<Transport> transports();
    Decoder newDecoder(SignalSink sink);
}

public interface Decoder {
    void onInput(RawInput input);         // transport, function, 값, 수신 시각
    void reset();
}
```

앱 쪽 사용 예:

```java
VehicleSession session = Vehicle.open(context, new Options().disable("tire.*"));
session.subscribe("vehicle.speed", listener);
session.start();
```

## 계약

### 기존 core에서 바꿀 것

- 시각: `currentTimeMillis()` → `elapsedRealtime()`. core는 순수 Java이므로 시계를 주입한다.
- 구독: 등록 직후 마지막 값을 한 번 보낸다.
- 전달: 콜백은 한 스레드에서 순서대로 호출한다. 느린 구독자가 수신 스레드를 막지 않고, 밀리면 오래된 값을 버린다.
- `SignalReading`: 마지막 유효값과 그 시각을 추가한다. Dashboard의 "유지" 상태는 앱 어댑터가 여기서 만든다.
- `SignalState`: `DISABLED`를 추가한다. `STALE` 전환도 구독자에게 알린다.
- `SignalInfo`의 검증 수준: `CAR_VERIFIED`, `PORTED`, `CANDIDATE`, `EXPERIMENTAL`. 근거 없이 올리지 않는다.

### 앱 어댑터의 상태 대응

| 라이브러리 | Dashboard 상태 |
|---|---|
| `AVAILABLE` | 정상 |
| `NOT_RECEIVED` | 미수신 |
| `STALE` | 오래됨 (마지막 값을 보이면 "유지") |
| `UNSUPPORTED`, `DISABLED` | 미지원 |
| `ERROR`, `PERMISSION_DENIED`, `CLOSED` | 오류 |

### 신호 목록 (`78edc0b` 코드 기준)

`H`는 HSCAN function(16진), `N`은 N모드 콜백, `M`은 MICOM 속도 콜백, `—`는 경로 없음. 코드에 경로가 있다는 뜻이며 실차 수신을 뜻하지 않는다.

| 신호 ID | 단위 | js_kr | pd_kr | jsn_kr |
|---|---|---|---|---|
| `vehicle.ignition` | bool | BCM | BCM | BCM |
| `vehicle.speed` | km/h | M | H02 | M |
| `vehicle.wheel_speed.{fl,fr,rl,rr}` | km/h | N | N | H6E, N |
| `vehicle.acceleration.lateral` | G | H13, N | H13, N | N |
| `vehicle.acceleration.longitudinal` | G | H13, N | H13, N | N |
| `engine.rpm` | rpm | N | H08, N | N |
| `engine.oil_temperature` | °C | H0D, N | H0D, N | N |
| `engine.coolant_temperature` | °C | H09, N | H09, N | N |
| `engine.intake_temperature` | °C | H0B | H0B | H23 |
| `engine.throttle` | % | H09, N | H09, N | N |
| `engine.power` (derived) | PS | N | H, N | N |
| `engine.torque` (derived) | N·m | N | H, N | N |
| `engine.boost` (derived) | bar | H, N | H, N | N |
| `driver.accelerator_pedal` | % | H09 | H09 | — |
| `transmission.selector` | P/R/N/D/M | H1D·1E | H1D·1E | — |
| `transmission.gear` | 단 | H1D·1E, N | H1D·1E, N | N (전진 단수) |
| `chassis.brake_pressure` | bar | H13, N | H13, N | N |
| `chassis.steering_angle` | ° | H19, N | H19, N | N |
| `chassis.steering_rate` | °/s | H19 | H19 | H53 |
| `chassis.{tcs,esc,abs}_state` | 0/1 | — | — | H5A |
| `chassis.{tcs,esc}_enabled`, `chassis.abs_warning` | 0/1 | H1C | H1C | — |
| `chassis.elsd` | 없음 | — | — | — |
| `environment.ambient_temperature` | °C | N | H14 | N |
| `tire.pressure.{fl,fr,rl,rr}` | psi | H20, N | H20, N | N |
| `electrical.battery_soc` | % | H00 | H00 | H07 |
| `electrical.battery_voltage` | V | H0A (후보) | H00 | H07 |
| `cluster.average_fuel_economy` | km/L | H04 | — | — |
| `cluster.range` | km | H04 | — | — |
| `drive.mode` | NORMAL/SPORT/ECO/SMART | H04 | — | — |
| `transmission.dct_temperature.{odd,even}` | °C | 능동 요청 | — | — |
| `experimental.fuel_economy` | km/L | H22 + 속도 | — | — |

`N`의 휠 속도는 `onNModeZeroSpeedChanged`로 받는데, 코드 주석상 수집한 기본 클래스에는 전달 경로가 없다.

### 이식할 때 그대로 재현할 동작

고칠 점이 보여도 먼저 같은 결과를 만든 뒤 별도 작업으로 바꾼다.

- `js_kr`는 HSCAN `02`, `08`, `14`를 버린다. 그 결과 JS의 HSCAN 토크·출력 계산은 실행되지 않고 N모드 경로만 남는다.
- `pd_kr`는 MICOM 속도와 N모드 단위 콜백을 쓰지 않는다.
- 두 경로가 있는 신호는 나중에 온 값이 덮는다. `sourceId`를 남기고, 신호별 단일 출처는 실차 기록을 보고 정한다.
- 점화가 바뀌면 값과 디코더 상태를 모두 지운다. `js_kr`는 HSCAN이 끊겨도 타이어 공기압을 지운다.
- 만료: JS 빠른 신호 2초, 느린 신호 60초, 외기온·공기압은 시간 만료 없음, DCT 온도 5초, PD·JSN 60초.
- 단위: 속도는 km/h, 공기압은 psi로 환산한다. 조향각은 원래 부호를 내보내고 화면용 반전은 앱이 한다.
- HSCAN 대기열은 32개이고, 넘치면 오래된 것을 버린 뒤 프레임 조립을 초기화한다.

## 단계

| 단계 | 할 일 | 완료 기준 |
|---|---|---|
| 0. 준비 | 새 저장소(새 이력), 이름, MIT LICENSE와 NOTICE, 목표 문서 | 확정 항목 4번 결정. 저작권 표시 유지 |
| 1. 계약 | 신호 목록, `VehicleProfile`, core 변경, Fake, 계약 테스트 | 위 신호가 모두 목록에 있고 Fake가 테스트를 통과. 확정 항목 1~3 결정 |
| 2. 해석 이식 | PD → JSN → JS 순서. Dashboard 테스트의 입력을 함께 이식 | 같은 입력에 `78edc0b`와 값·유효성·만료가 일치 |
| 3. 수신 이식 | hscan_mux 연속 수신, N모드, MICOM, BCM 초기값, PGS, 재시도, 활성 설정 | 호스트 대역으로 시작·중지·재연결·점화 전환 통과 |
| 4. 점검 앱 | 라이브러리만 쓰는 최소 앱과 원시 기록 기능 | APK 빌드. 앱이 OEM API를 직접 부르지 않음 |
| 5. 실차 확인 | 사용자가 설치·실행하고 결과를 전달 | profile별로 확인한 신호의 검증 수준 갱신 |
| 6. Dashboard 연결 | Dashboard 저장소에서 js-api 어댑터와 전환 스위치 추가 | 기존 경로와 하나만 선택되고, 엔진 수정 없이 연결 |
| 7. 공개 | README, 지원 범위표, 새 차량 추가 안내 | 공개 대상에 OEM 파일·APK·키·개인 경로가 없음 |

6단계는 Dashboard 분리 계획의 4단계에 해당하며 엔진 어댑터 골격이 먼저 필요하다. 0~5단계는 Dashboard와 독립적으로 진행할 수 있다.

### 이식에 쓸 Dashboard 테스트

`dashboard/js/tests/`의 `HscanFrameDecoderTest`, `HscanTelemetryTest`, `PdJsTelemetryTest`, `AdditionalTelemetryTest`, `StandaloneTelemetryTest`, `JsRetainedTelemetryTest`, `TirePressureTest`, `JsFuelEconomyTest`.

## 활성 설정과 미지원 차량

- `Options`에서 신호 또는 묶음을 끈다. 켠 신호에 필요 없는 transport는 시작하지 않는다.
- 차량은 제품·빌드·SDK로 자동 판별한다. 차종을 직접 지정해도 판별 검사를 건너뛰지 않는다.
- 등록되지 않은 차량은 해석값을 내보내지 않는다. 새 차량 기여를 위한 원시 기록은 명시적으로 켠 경우에만 읽기 전용으로 동작한다.

## 위험과 미확인

- 현행 HMD5 입력에서 위 OEM 경로의 계약·권한이 확인되지 않았다. Dashboard 코드가 쓴다는 사실은 실차 검증이 아니다.
- Dashboard 배포 APK는 공개 AOSP platform 테스트 키로 서명한다. 라이브러리를 쓰는 앱에도 같은 서명이나 권한이 필요한지 확인해야 한다. 공개 안내에 영향을 준다.
- 여러 앱이 `hscan_mux`에 동시에 접속할 수 있는지 확인해야 한다.
- `js_kr` 해석의 상당수는 PD를 바탕으로 한 후보다.
- `jsn_kr`의 HSCAN function 구성은 `jsn` `a04c469`와 같다. 계산식과 N모드 해석의 차이는 2단계에서 대조한다.

## 1차 범위 밖

미디어 모듈, 명령, Binder 서비스, 기존 조사용 source 12종의 공개, 화면 설정과 테마.

## 작업 경계

실차 ADB와 설치는 사용자가 수행한다. 커밋·푸시와 저장소 공개는 별도 승인 후 한다. 기존 [작업 규칙](../AGENTS.md)을 따른다.
