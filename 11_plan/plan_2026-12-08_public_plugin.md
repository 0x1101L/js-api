# 공개 차량 데이터 플러그인 전환 계획

2026-12-08 (KST) · 상태: **공통 계약 확정, 구현 진행 중.** 이 문서는 구현이나 실차 동작의 증거가 아니다.

## 입력과 기준

- 어댑터 참고 자료: [engine_adapter_reference.md](../../dashboard/js/@memory/12_logic/engine_adapter_reference.md)
- Dashboard 엔진 분리 계획: [plan_2026-12-08_engine_app_studio_split.md](../../dashboard/js/@memory/11_plan/plan_2026-12-08_engine_app_studio_split.md)
- 이식 원본: `dashboard/js` `dev` `78edc0b`의 `apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/`. 차량별 디코더가 `js/`, `pd/`, `jsn/`으로 나뉘어 있다.
- 대조 원본: `dashboard/jsn` `a04c469`, `dashboard/pd-1` `a9bd023`
- 재사용할 기존 코드: `prototype/vehicle-api-core/`

## 목표

여러 차량을 지원하는 **오픈소스 차량 데이터 라이브러리** `js-api`를 만든다. 앱은 차종을 몰라도 같은 API로 데이터를 받는다. 첫 지원 대상은 `js_kr`, `pd_kr`, `jsn_kr`이고 첫 사용자는 Dashboard다.

이 계획은 기존 [프로젝트 목표](../10_specification/project_goal.md)의 "JS 전용, 최대한 많은 API 조사"와 범위가 다르다. 저장소는 당분간 비공개로 두고, 공개할 때는 이름 그대로 현재 저장소를 전환한다. 라이브러리 코드는 기존 조사 자료와 폴더를 나누고, 공개 API에는 검증 가능한 수신 경로만 넣는다.

## 확정한 결정 (2026-12-08, 사용자)

1. 차량별 디코더를 `js-api`로 옮긴다.
2. 신호 이름은 `js-api`가 정한다.
3. 단위는 앱의 설정값을 따른다. 시작할 때 고정하지 않고 실행 중에도 바꿀 수 있다.
4. 출력·토크·부스트를 포함한 모든 해석과 계산은 `js-api`가 한다. Dashboard는 표시만 한다.
5. DCT 온도 같은 선택 기능은 앱이 설정값을 보내고, 차량 연결과 송수신은 `js-api`가 한다.
6. 이름은 `js-api`를 유지한다. 저장소는 아직 비공개로 둔다. 공개할 때도 이름은 바꾸지 않는다.
7. 여러 앱의 DCT 요청 중복은 지금은 허용한다. `js-api`를 쓰는 다른 앱이 생기면 다시 검토한다.
8. 만료 판정은 `js-api`가 한다.
9. 앱은 초기화 시 `VehicleType`을 지정한다. 기기 정보는 지정한 프로필의 호환성 확인에 사용한다. 확인할 수 없거나 맞지 않으면 제한 모드로 연다.
10. 플러그인 상태 조회와 구독은 차종 공통 API로 제공한다. 미지원·미수신·만료·비활성·오류 신호는 현재값을 `null`로 보내고 사유는 상태로 전달한다. 유효한 `0`과 `false`는 그대로 전달한다.
11. 같은 신호에 유효한 HSCAN 값이 있으면 우선한다. 없으면 나머지 출처 가운데 최신 유효값을 사용한다. 앱과 세션의 동시 사용을 지원한다.
12. 원시 데이터는 정상·제한 모드 모두에서 조회한다. 수집을 켜면 세션 메모리에 출처와 데이터 종류별 최신 1건만 유지한다. 테스터가 스냅샷을 JSON으로 내보내고 필요하면 원시 이벤트를 구독해 필요한 구간만 기록한다.
13. 후속 미디어 단계에서 AVRCP를 같은 플러그인으로 제공한다. 저장소 공개와 첫 배포는 이번 구현 범위에서 뺀다.

**미정:** Dashboard 엔진의 어댑터 인터페이스 모양. 0~5단계는 이 결정 없이 진행하고, 6단계 전에 정한다.

## 책임 경계

| `js-api` | 앱 (Dashboard) |
|---|---|
| 프로필 선택과 호환성 확인, 연결, 수신, 요청 송신 | 설정 화면과 설정값 저장 |
| 해석, 계산, 단위 환산, 부호 규약 | 화면 배치, 테마, 글꼴 |
| 점화, 재시도, 상태·만료·유지 판정 | 상태를 어떻게 보일지 |
| 지원 신호 목록, 검증 수준 | 그래프 기록, 소수점 형식, 변속 안내등, 게이지 범위 |

앱은 OEM API, 소켓, 차량 Binder를 직접 부르지 않는다. `js-api`는 Dashboard·엔진 타입을 모른다.

## 설계 결론

| 항목 | 결정 |
|---|---|
| 배포 형태 | 앱에 넣는 JAR 라이브러리 (API 17, Java 7). Binder 서비스는 1차 범위 밖 |
| 구조 | 공통 core + 공통 transport + 차량별 profile |
| 공개 API | 차종과 무관하게 같다. 차이는 지원 신호 목록으로 알린다 |
| 신호 이름 | 출처를 넣지 않는다 (`vehicle.speed`) |
| 전달 | 수신 즉시 push. 시각은 `elapsedRealtime()` |
| 계산값 | `derived`로 표시 |
| 차량 제어 | 없음. 데이터를 읽기 위한 요청 송신은 앱이 설정으로 켠 경우만 |
| 설정 | 앱이 저장하고 전달한다. `js-api`는 저장하지 않는다 |

## 구조

```text
앱 (Dashboard, 다른 앱)
  │  VehicleSession: settings, capabilities, subscribe, read, status
core       설정, 수명, 점화, 재시도, 전달, 만료, 단위 환산
  ├─ transport   hscan_mux, MICOM 속도, N모드, BCM 점화, PGS,
  │              HSCAN MICOM 요청, 표시 제한 조회
  └─ profile     js_kr, pd_kr, jsn_kr  (호환성 확인, 신호 목록, 해석, 계산, 만료 정책)
fake       profile 목록 기반의 가짜·재생 데이터
```

```java
public interface VehicleProfile {
    String id();                          // "js_kr"
    boolean matches(BuildInfo build);     // product, incremental, SDK
    List<SignalInfo> signals();           // 단위 종류, 형식, 만료, 검증 수준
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
VehicleSession session = JsApi.open(context, VehicleType.JS_KR, settings);
session.subscribeSignal("vehicle.speed", listener);

// 실행 중 설정 변경
session.updateSettings(settings.withUnit("km/h", "mph"));
```

## 설정

`Settings`는 한 번에 통째로 바꾸는 불변 객체다. 시작할 때 넘기고 언제든 다시 넘길 수 있다.

| 설정 | 기본값 | 바꾸면 |
|---|---|---|
| 단위 | 아래 표 | 마지막 값을 새 단위로 다시 보낸다 |
| 신호·묶음 끄기 (`tire.*`) | 모두 켬 | `DISABLED` 전달. 필요 없어진 transport는 중지 |
| DCT 온도 읽기 | **끔** | 켜면 요청 시작, 끄면 중지하고 리스너 해제 |
| 변속기 종류 (자동 추정, DCT, 수동) | 자동 추정 | `transmission.type`과 DCT 요청 조건에 반영 |
| 원시 기록 | 끔 | 켜면 최신 원시 입력을 조회·구독할 수 있다. 끄거나 세션을 종료하면 보관한 값을 지운다 |

### 단위

| 종류 | 기본 | 선택 | 대상 |
|---|---|---|---|
| 속도 | km/h | mph | `vehicle.speed`, 휠 속도 |
| 거리 | km | mi | `cluster.range` |
| 온도 | °C | °F | 모든 온도 |
| 타이어 공기압 | psi | kPa, bar | `tire.pressure.*` |
| 압력 | bar | psi, kPa | 부스트, 브레이크 압력 |
| 토크 | N·m | kgf·m, lb·ft | `engine.torque` |
| 출력 | PS | hp, kW | `engine.power` |
| 연비 | km/L | L/100km, mpg(US) | 연비 신호 |

- 디코더·계산·만료는 기본 단위로 처리하고, **환산은 전달 직전에만** 한다.
- 모든 `SignalReading`은 값의 단위를 함께 담는다.
- 단위 변경은 새 수신이 아니다. 수신 시각을 바꾸지 않는다.
- L/100km에서 연비 0은 값 없음으로 보낸다.
- `SignalReading`은 기본 단위 값도 함께 담고 `Units.convert()`를 공개한다. 엔진은 그래프 기록을 기본 단위로 보관하고 표시할 때 환산한다. 환산 함수를 엔진에 연결하는 방법은 어댑터 인터페이스와 함께 정한다.
- 앱의 단위 설정과 차량 계기판의 단위 설정은 별개다. 디코더가 차량 입력 단위를 기본 단위로 바꾼다.

### 주행가능거리의 차량 입력 단위

현재 코드는 `cluster.range` 원시값을 항상 km로 다룬다. 계기판을 마일로 바꿨을 때 원시값도 마일이 되는지는 확인되지 않았다.

- 이식 시점에는 현재 동작(km)을 유지한다.
- 실차에서 계기판을 마일로 바꿔 원시값을 대조한다.
- 원시값이 바뀌면, 차량의 속도 단위 신호(JS·JSN은 N모드 단위, PD는 `H02`)가 마일일 때 거리 입력도 마일로 해석한다. 별도 앱 설정은 두지 않는다.
- 이후 출력은 앱의 거리 단위 설정을 따른다.

### DCT 온도 요청

현재 `JsDctClient`는 HSCAN MICOM 서비스로 TCU에 `22 01 A4`를 **송신**한다. 다음 조건을 모두 만족할 때만 보낸다.

- 설정에서 켬, `js_kr`, 점화 켜짐, 세션 실행 중
- 변속기 설정이 수동이 아님 (현재 코드에는 없는 추가 조건)

현재 동작을 유지한다: 한 번에 하나, 응답 대기 2.5초, 간격 3.5초, 응답 누락·거절·길이 부족 3회면 중단, 서비스 오류는 5초 뒤 재시도. 중단된 뒤에는 설정을 껐다 켜거나 세션을 다시 시작해야 한다.

## 계약

- 정상·제한 여부와 제한 사유는 플러그인 상태로 제공한다. 신호의 상태와 수신 시각은 각 신호에 담는다. 마지막 유효값 유지가 필요한 경우 현재 `null` 값과 구분해 마지막 값과 수신 시각을 제공한다.
- 원시 스냅샷은 수신 경로 ID, 데이터 종류, 단조 시계 수신 시각, 원시값을 돌려준다. 같은 경로와 종류의 새 데이터가 도착할 때 기존 항목을 덮어쓴다. 테스터 JSON은 차종 enum과 플러그인 상태를 함께 담으며 바이트 데이터는 hex로 표현한다.
- 연속 기록은 소비 앱에서 구독해 저장한다. 플러그인에는 누적 파일 기록을 두지 않는다.

### 기존 core에서 바꿀 것

- 시각: `currentTimeMillis()` → `elapsedRealtime()`. core는 순수 Java이므로 시계를 주입한다.
- 구독: 등록 직후 마지막 값을 한 번 보낸다.
- 전달: 콜백은 한 스레드에서 순서대로 호출한다. 느린 구독자가 수신 스레드를 막지 않고, 밀리면 오래된 값을 버린다.
- `SignalReading`: 마지막 유효값과 그 시각, "유지" 표시를 추가한다. 유지 판정은 profile이 한다.
- `SignalState`: `DISABLED`를 추가한다. `STALE` 전환도 구독자에게 알린다.
- `SignalInfo`의 검증 수준: `CAR_VERIFIED`, `PORTED`, `CANDIDATE`, `EXPERIMENTAL`. 근거 없이 올리지 않는다.

### 앱 어댑터의 상태 대응

| `js-api` | Dashboard 상태 |
|---|---|
| `AVAILABLE` | 정상 |
| `NOT_RECEIVED` | 미수신 |
| `STALE` | 오래됨 |
| 유지 표시 | 유지 (마지막 값 표시) |
| `UNSUPPORTED`, `DISABLED` | 미지원 |
| `ERROR`, `PERMISSION_DENIED`, `CLOSED` | 오류 |

### 신호 목록 (`78edc0b` 코드 기준)

`H`는 HSCAN function(16진), `N`은 N모드 콜백, `M`은 MICOM 속도 콜백, `—`는 경로 없음. 코드에 경로가 있다는 뜻이며 실차 수신을 뜻하지 않는다. 단위는 기본 단위다.

| 신호 ID | 단위 | js_kr | pd_kr | jsn_kr |
|---|---|---|---|---|
| `vehicle.ignition` | bool | BCM | BCM | BCM |
| `vehicle.display_restriction` | bool | OEM 조회 | OEM 조회 | OEM 조회 |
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
| `transmission.type` | DCT/수동 | 설정 또는 추정 | — | — |
| `transmission.selector` | P/R/N/D/M | H1D·1E | H1D·1E | — |
| `transmission.gear` | 단 | H1D·1E, N | H1D·1E, N | N (전진 단수) |
| `transmission.dct_temperature.{odd,even}` | °C | 요청 | — | — |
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
| `experimental.fuel_economy` | km/L | H22 + 속도 | — | — |

- `N`의 휠 속도는 `onNModeZeroSpeedChanged`로 받는데, 코드 주석상 수집한 기본 클래스에는 전달 경로가 없다.
- `vehicle.display_restriction`은 점화·차종 판별과 무관하게 읽고, `start` 전에도 `read`로 조회할 수 있어야 한다. 조회 실패는 해제가 아니라 미수신이다.

### 이식할 때 그대로 재현할 동작

고칠 점이 보여도 먼저 같은 결과를 만든 뒤 별도 작업으로 바꾼다.

- `js_kr`는 HSCAN `02`, `08`, `14`를 버린다. 그 결과 JS의 HSCAN 토크·출력 계산은 실행되지 않고 N모드 경로만 남는다.
- `pd_kr`는 MICOM 속도와 N모드 단위 콜백을 쓰지 않는다.
- 기존 이식 원본의 다중 출처 동작은 나중에 온 값이 덮는 방식이다. 플러그인에서는 유효한 HSCAN 입력을 우선하고, HSCAN에 유효한 값이 없으면 다른 출처 중 최신 유효값을 사용한다. HSCAN에 새 유효값이 오면 복귀한다. 출력에 선택된 `sourceId`와 원래 수신 시각을 담는다.
- 점화가 바뀌면 값과 디코더 상태를 모두 지운다. `js_kr`는 HSCAN이 끊겨도 타이어 공기압을 지운다.
- 만료: JS 빠른 신호 2초, 느린 신호 60초, 외기온·공기압은 시간 만료 없음, DCT 온도 5초, PD·JSN 60초.
- 조향각 부호는 Dashboard의 현재 화면 방향(원시값 반전)을 API 정의로 한다.
- HSCAN 대기열은 32개이고, 넘치면 오래된 것을 버린 뒤 프레임 조립을 초기화한다.

## 단계

| 단계 | 할 일 | 완료 기준 |
|---|---|---|
| 0. 준비 | 저장소 구성, MIT LICENSE와 NOTICE, 목표 문서 갱신 | 저작권 표시 유지. 작업 규칙이 이 계획과 일치 |
| 1. 계약 | 신호 목록, `Settings`, 단위 환산, `VehicleProfile`, core 변경, Fake | 위 신호가 모두 있고 실행 중 설정 변경까지 Fake 테스트 통과 |
| 2. 해석 이식 | PD → JSN → JS 순서. 계산과 만료·유지 판정 포함 | 같은 입력에 `78edc0b`와 값·유효성·만료가 일치 |
| 3. 수신·송신 이식 | hscan_mux, N모드, MICOM, BCM 초기값, PGS, 표시 제한, 재시도, DCT 요청 | 호스트 대역으로 시작·중지·재연결·점화·설정 전환 통과. DCT를 끄면 송신 0건 |
| 4. 점검 앱 | `js-api`만 쓰는 최소 앱과 원시 기록 | APK 빌드. 앱이 OEM API를 직접 부르지 않음 |
| 5. 실차 확인 | 사용자가 설치·실행하고 결과를 전달 | profile별 확인 신호의 검증 수준 갱신 |
| 6. Dashboard 연결 | Dashboard에 `js-api` 어댑터와 전환 스위치 추가, 설정값 전달 | 기존 경로와 하나만 선택됨. 확인 후 Dashboard의 수신·해석 코드 제거 |
| 7. 설명서 | 앱 연동 가이드와 테스터 디버깅 가이드 | 초기화·제한 모드·상태·신호 예제와 원시 JSON 내보내기 절차를 실제 API와 대조 |
| 8. 미디어 이식 | AVRCP와 위젯 미디어 수신을 `js-api`에 연결하고 재생 조작 계약을 정한다 | 소비 앱이 공통 미디어 API를 사용 |

- 0~5단계는 Dashboard와 독립적으로 진행할 수 있다. 6단계는 Dashboard 분리 계획의 4단계이며 엔진 어댑터 골격이 먼저 필요하다.
- 8단계 전까지 미디어(`MediaReceiver`, `MediaControl`, `MediaState`)는 Dashboard에 남는다.

### 별도 범위인 공개 전환의 참고 기록 (2026-12-08, `main` `6a6b6c1` 확인)

- `handoff/`의 APK 3개
- 로컬 경로(`/Users/...`)가 있는 파일 6개: `README.md`, `todo.md`, `10_specification/` 2개, `20_documents/` 2개
- 커밋 작성자 이메일
- 조사 기록, 분석 스크립트, 작업 규칙 문서

OEM 자산이 있는 `assets/`, `evidence/`는 추적되지 않는다. 파일을 지우는 커밋만으로는 이력에 남는다. 이력까지 정리할지는 전환 전에 사용자가 정한다.

### 이식에 쓸 Dashboard 테스트

`dashboard/js/tests/`의 `HscanFrameDecoderTest`, `HscanTelemetryTest`, `PdJsTelemetryTest`, `AdditionalTelemetryTest`, `StandaloneTelemetryTest`, `JsRetainedTelemetryTest`, `TirePressureTest`, `JsFuelEconomyTest`.

## 미지원 차량

- 앱이 지정한 프로필과 기기 정보가 맞지 않거나 호환성을 확인할 수 없으면 제한 모드로 연다. 제한 모드는 공통 상태, 지원 목록, 표시 제한 같은 차종 독립 조회를 제공한다.
- 제한 모드에서는 차량별 해석과 차량 데이터 요청을 시작하지 않는다. 원시 수집을 켜면 읽기 전용으로 접근 가능한 경로의 데이터를 조회·구독할 수 있다.

## 위험과 미확인

- 현행 HMD5 입력에서 위 OEM 경로의 계약·권한이 확인되지 않았다. Dashboard 코드가 쓴다는 사실은 실차 검증이 아니다.
- `cluster.range`의 차량 입력 단위는 실차 확인 전이다. `cluster.average_fuel_economy`는 차량 단위가 km/L일 때만 유효하다.
- 라이브러리는 앱마다 따로 동작한다. 여러 앱이 DCT 온도를 켜면 요청이 중복 송신된다. 지금은 허용하고 공개 안내에 적는다.
- Dashboard 배포 APK는 공개 AOSP platform 테스트 키로 서명한다. `js-api`를 쓰는 앱에도 같은 서명이나 권한이 필요한지 확인해야 한다.
- 여러 앱·세션의 동시 사용을 지원 전제로 두고, 서로 독립적으로 시작·종료할 수 있는지와 실제 소켓의 동시 접속을 검증한다.
- `js_kr` 해석의 상당수는 PD를 바탕으로 한 후보다.
- `jsn_kr`의 HSCAN function 구성은 `jsn` `a04c469`와 같다. 계산식과 N모드 해석의 차이는 2단계에서 대조한다.

## Dashboard 쪽에 전달할 변경

[어댑터 참고 자료](../../dashboard/js/@memory/12_logic/engine_adapter_reference.md)의 아래 제안은 이 결정과 다르다. Dashboard 작업에서 갱신해야 한다.

| 참고 자료의 제안 | 이 계획 | 상태 |
|---|---|---|
| 규격은 엔진이 정한다 | 차량 신호 이름은 `js-api`가 정한다 | 확정 |
| 신호마다 단위를 하나로 고정 | 앱 설정에 따라 바뀌고, 값에 단위가 함께 온다 | 확정 |
| 출력·토크·부스트 계산은 앱 어댑터 | `js-api` | 확정 |
| 만료는 어댑터가 판정 | `js-api`가 판정하고 앱 어댑터는 옮기기만 한다 | 확정 |
| 인터페이스 초안: `read`, `media`, `send` | 설정 전달과 단위 환산 통로가 추가로 필요하다 | **미정** |

## 1차 범위 밖

차량 제어 명령, Binder 서비스, 기존 조사용 source 12종을 공개 API에 포함하기, 화면 설정과 테마, 미디어(8단계).

## 작업 경계

실차 ADB와 설치는 사용자가 수행한다. 커밋·푸시와 공개 전환은 별도 승인 후 한다. 기존 [작업 규칙](../AGENTS.md)을 따른다.
