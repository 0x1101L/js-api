# js-api 차량 플러그인 API 레퍼런스

**빌드 대상** Android 4.2.2 (API 17), Java 7 · **라이브러리** `js-api-plugin-api17.jar`

이 문서는 앱이 사용하는 읽기 API를 설명한다. 처음 연결하는 경우 [앱 연동 가이드](vehicle_plugin_integration.md), 장치에서 원시 데이터를 확인하는 경우 [테스터 디버깅 가이드](vehicle_plugin_debugging.md)를 참고한다. 세 차종의 디코더는 호스트에서 검증했으며, 현행 HMD5의 OEM 접근 권한과 실제 신호 수신 여부는 확인이 남아 있다.

| 타입 | 용도 |
|---|---|
| [`JsApi`와 `VehicleType`](#초기화) | 차종을 지정해 열기 |
| [`VehicleSession`](#vehiclesession) | 상태·값 조회, 구독, 종료 |
| [`SignalReading<T>`와 `SignalState`](#신호-읽기) | 값, 단위, 출처, 시각과 가용성 |
| [`VehicleSession.Settings`와 `Units`](#설정과-단위) | 원시 수집과 표시 단위 설정 |
| [`VehicleSession.RawSnapshot`](#원시-데이터) | 최신 입력 조회, 원시 이벤트 구독 |

## 초기화

`org.jsapi.integration.plugin.JsApi`

```java
public static VehicleSession open(Context context, VehicleType type,
        VehicleSession.Settings settings)
```

| 매개변수 | 의미 |
|---|---|
| `context` | Android `Context`. 수집 경로에는 애플리케이션 컨텍스트를 우선 사용한다. |
| `type` | `org.jsapi.plugin.VehicleType`의 `JS_KR`, `PD_KR`, `JSN_KR` 중 하나 |
| `settings` | 초기 설정. 일반 연동에서는 `Settings.profileDefaults(false)`로 시작한다. |

**반환값** 곧바로 수집을 시작하는 `VehicleSession`. OEM 연결과 데이터 수신은 이후 진행된다.

**예외** 세 인수 중 하나라도 `null`이면 `IllegalArgumentException`을 던진다.

| `Status.getMode()` | 의미 |
|---|---|
| `NORMAL` | Android API 17이며 `Build.PRODUCT`가 선택 차종의 제품명(`js_kr`, `pd_kr`, `jsn_kr`)과 일치한다. 신호 수신은 신호별 상태에서 확인한다. 차량별 해석은 점화 ON을 확인한 뒤 시작한다. |
| `LIMITED` | 기본 기기 조건이 맞지 않거나 제품명을 확인할 수 없다. `Status.getReason()`으로 사유를 확인한다. 표시 제한 조회와 설정으로 활성화한 HSCAN 원시 청크 수집을 시도할 수 있다. |

## VehicleSession

`org.jsapi.plugin.VehicleSession`

| 메서드 | 반환값과 동작 |
|---|---|
| `VehicleType getVehicleType()` | 초기화에 사용한 차종 |
| `Status getStatus()` | 현재 모드와 사유. 신호마다 다른 접근 성공 여부는 해당 신호를 조회한다. |
| `Set<String> getSupportedSignals()` | 현재 세션의 신호 ID 목록을 읽기 전용 복사본으로 반환한다. 실제 수신 여부는 `getSignal()`로 확인한다. |
| `SignalReading<?> getSignal(String id)` | 현재 선택된 신호를 설정 단위로 반환한다. |
| `Map<String, SignalReading<?>> getSignals(Collection<String> ids)` | 여러 신호를 같은 순간의 상태로 읽는다. 받은 순서대로 ID별 결과를 담은 읽기 전용 `Map`이며, 각 값은 `getSignal`과 같다. 읽는 도중에는 새 입력이 반영되지 않는다. 화면을 주기적으로 그리는 앱에 알맞다. |
| `SignalReading<?> getBaseSignal(String id)` | 같은 신호를 표시 단위 변환 전 값으로 반환한다. |
| `SignalReading<?> getLastValid(String id)` | 보관 중인 마지막 유효 표본을 기본 단위로 반환한다. 표본이 없거나 초기화됐으면 `null`이다. 점화가 바뀌면 차량 신호의 보관값도 지운다. 조회 사이에 들어왔다 사라진 값도 남는다. 셀렉터와 기어의 보관값은 출처와 수신 시각이 같으면 함께 받은 것으로 볼 수 있다. |
| `Subscription subscribeSignal(String id, SignalListener listener)` | 신청 시점의 현재값을 큐에 넣고 이후 선택한 값의 변경을 전달한다. |
| `Subscription subscribeStatus(StatusListener listener)` | 신청 시점의 상태를 큐에 넣고 이후 플러그인 상태 변경을 전달한다. |
| `Settings getSettings()` / `void updateSettings(Settings value)` | 설정을 읽거나 불변 설정 객체 전체를 교체한다. |
| `void close()` / `boolean isClosed()` | 수집을 닫고 저장된 원시값과 구독을 정리한다. `close()`는 여러 번 호출할 수 있다. 이미 시작된 차량·시스템 서비스 호출이 끝나기를 기다리지는 않는다. |
| `boolean isTerminated()` | `close()`가 끝났고 세션이 시작한 차량·시스템 서비스 호출과 DCT 리스너 해제가 모두 돌아왔으면 `true`. 닫기 전에는 `false`다. 기다리지 않고 바로 반환하며 닫은 뒤에도 부를 수 있다. 서비스가 끝내 응답하지 않으면 계속 `false`이므로 기다리는 쪽에서 시간 제한을 둔다. |

`SignalListener.onSignal(SignalReading<?> reading)`과 `StatusListener.onStatus(Status status)`는 Android 세션의 작업 스레드에서 실행된다. UI 갱신은 메인 스레드로 넘긴다. 콜백 큐가 가득 차면 오래된 미전달 이벤트가 빠질 수 있다. 현재값이 필요하면 조회 메서드를 사용한다. 조회 메서드는 어느 스레드에서나 부를 수 있다.

`org.jsapi.core.Subscription.close()`는 해당 구독을 해제한다. 이미 실행 중인 콜백은 마칠 수 있으므로 화면이나 세션을 교체했다면 콜백이 어느 세션에서 왔는지 확인한다. 세션 종료 후 신호·원시값 조회, 구독, 설정 변경은 `IllegalStateException`을 던진다. 빈 신호 ID, `null` ID 목록, `null` 리스너, `null` 설정은 `IllegalArgumentException`의 원인이 된다.

## 신호 읽기

`org.jsapi.core.SignalReading<T>`는 변경할 수 없는 한 건의 표본이다.

| 메서드 | 반환값 |
|---|---|
| `getSignalId()` | 조회한 신호 ID |
| `getValue()` | 값 또는 `null`. 수치형은 `Number`로 다루면 단위 변환 전후의 구체 타입이 달라도 읽을 수 있다. |
| `getUnit()` | 예를 들어 `km/h` 또는 `mph`. 단위가 없는 신호는 빈 문자열 또는 `null`일 수 있다. |
| `getSourceId()` | 선택된 표본의 출처. 아직 표본이 없으면 `session`이 반환될 수 있다. |
| `getReceivedAtMillis()` | 기기 부팅 이후 흐른 밀리초 기준의 수신 시각. 표본이 없는 응답에는 0이 들어갈 수 있다. |
| `getState()` / `isAvailable()` | `SignalState` 또는 `AVAILABLE` 여부 |
| `getErrorCode()` / `getDetail()` | 제공 가능한 오류 코드와 보조 설명. 없으면 `null`이다. `AVAILABLE`인 JS 속도의 `getDetail()`은 [가정한 단위](#프로필별-신호-목록)를 알릴 수 있다. |
| `getRawValue()` | 해당 표본에 포함된 선택적 원시 스칼라. 프레임 바이트는 원시 스냅샷 API로 조회한다. |

| 상태 | 해석 |
|---|---|
| `AVAILABLE` | 현재값을 사용할 수 있다. `0`과 `false`도 유효한 값이다. |
| `NOT_RECEIVED` | 현재 제공할 값이 없다. 수신 대기 또는 0 km/L를 L/100km로 표시하는 경우가 해당한다. |
| `STALE` | 이전 표본이 만료됐거나 해당 출처가 끊겼다. 현재값은 `null`이며, 유지해서 표시하려면 `getLastValid()`를 확인한다. |
| `UNSUPPORTED` | 현재 세션의 지원 목록에 없는 신호다. |
| `PERMISSION_DENIED` / `ERROR` | 접근이 거부됐거나 입력 경로에서 오류가 발생했다. |
| `CLOSED` | 공통 코어의 종료 상태 값이다. Android 플러그인 세션의 종료 여부는 `isClosed()`로 확인한다. |

같은 신호에 유효한 HSCAN 읽기가 있으면 우선한다. 없으면 다른 출처 중 수신 시각이 가장 최근인 유효값을 선택한다. 변환과 출처 선택은 선택한 표본의 수신 시각을 그대로 사용한다. 수신 시각을 달력 시각으로 표시하거나 다른 기기의 시각과 비교하려면 별도 기준이 필요하다. [Android SystemClock 레퍼런스](https://developer.android.com/reference/android/os/SystemClock#elapsedRealtime())

### 자주 쓰는 신호

| ID | 값의 타입 | 기본 단위 또는 의미 |
|---|---|---|
| `vehicle.speed` | `Number` | km/h |
| `vehicle.ignition` | `Boolean` | 점화 상태 |
| `vehicle.display_restriction` | `Boolean` | 표시 제한 여부. 조회 실패 시 상태를 확인한다. |
| `engine.rpm` | `Number` | rpm |
| `vehicle.rear_view` | `Boolean` | [후방 카메라 화면](#후방-카메라-화면) 표시 여부 |
| `hscan.connection`, `nmode.connection`, `micom.connection`, `ignition.connection`, `pgs.connection` | `Boolean` | 해당 입력의 연결 또는 등록 성공 시 `true`. 실패 시 값은 `null`이고 `getErrorCode()`에 이유가 있다. |
| `dct.connection` | `Boolean` | JS만. DCT 온도 요청 경로의 등록 성공 시 `true`. 등록이나 요청이 실패하면 값은 `null`이고 `getErrorCode()`에 이유가 있다. 온도 요청이 꺼져 있거나 꺼지면 `NOT_RECEIVED`다. |
| `hfp.connection` | `Boolean` | JS만. [휴대전화 상태](#휴대전화-상태) 수신 등록 성공 시 `true`. 앱에 `BLUETOOTH` 권한이 없으면 `PERMISSION_DENIED`다. 휴대전화 연결 여부는 `phone.connected`로 확인한다. |

등록에 실패한 OEM 입력(N모드, MICOM, 점화, 후방 카메라)은 2초 뒤 다시 시도하고 간격을 30초까지 두 배씩 늘린다. `ABI_UNAVAILABLE`(클래스나 메서드가 없음)은 다시 시도하지 않는다. 등록 성공은 값 수신을 뜻하지 않는다.

## 프로필별 신호 목록

`NORMAL` 세션의 `getSupportedSignals()`는 아래 ID를 반환한다. 표의 칸은 그 차종에서 값을 만들 수 있는 입력 경로이고, `—`는 후보가 아니라는 뜻이다. 후보 목록은 권한 승인, 연결 또는 실제 수신을 보장하지 않는다. `LIMITED` 세션은 `vehicle.display_restriction`과 `hscan.connection`만 선언한다. 현행 HMD5의 OEM 권한과 실차 수신은 미확인이다.

**모든 차종 공통** `vehicle.ignition`, `vehicle.rear_view`, `vehicle.display_restriction`, `hscan.connection`, `nmode.connection`, `ignition.connection`, `pgs.connection`. JS와 JSN에는 `micom.connection`이, JS에는 `dct.connection`, `hfp.connection`이 추가된다.

| 신호 ID | 단위 | JS | PD | JSN |
|---|---|---|---|---|
| `vehicle.speed` | km/h | MICOM · HSCAN | HSCAN | MICOM |
| `vehicle.wheel_speed.{fl,fr,rl,rr}` | km/h | N모드 | N모드 | HSCAN · N모드 |
| `vehicle.acceleration.lateral` | G | HSCAN · N모드 | HSCAN · N모드 | N모드 |
| `vehicle.acceleration.longitudinal` | G | HSCAN · N모드 | HSCAN · N모드 | N모드 |
| `transmission.selector` | — | HSCAN | HSCAN | — |
| `transmission.gear` | — | HSCAN · N모드 | HSCAN · N모드 | N모드 |
| `drive.mode` | — | HSCAN | — | — |
| `engine.rpm` | rpm | N모드 | HSCAN · N모드 | N모드 |
| `engine.throttle` | % | HSCAN · N모드 | HSCAN · N모드 | N모드 |
| `driver.accelerator_pedal` | % | HSCAN | HSCAN | — |
| `engine.oil_temperature` | °C | HSCAN · N모드 | HSCAN · N모드 | N모드 |
| `engine.coolant_temperature` | °C | HSCAN · N모드 | HSCAN · N모드 | N모드 |
| `engine.intake_temperature` | °C | HSCAN | HSCAN | HSCAN |
| `engine.power` | PS | N모드 | HSCAN · N모드 | N모드 |
| `engine.torque` | N·m | N모드 | HSCAN · N모드 | N모드 |
| `engine.boost` | bar | HSCAN · N모드 | HSCAN · N모드 | N모드 |
| `chassis.brake_pressure` | bar | HSCAN · N모드 | HSCAN · N모드 | N모드 |
| `chassis.steering_angle` | ° | HSCAN · N모드 | HSCAN · N모드 | N모드 |
| `chassis.steering_rate` | °/s | HSCAN | HSCAN | HSCAN |
| `chassis.tcs_state` | — | — | — | HSCAN |
| `chassis.esc_state` | — | — | — | HSCAN |
| `chassis.abs_state` | — | — | — | HSCAN |
| `chassis.tcs_enabled` | — | HSCAN | HSCAN | — |
| `chassis.esc_enabled` | — | HSCAN | HSCAN | — |
| `chassis.abs_warning` | — | HSCAN | HSCAN | — |
| `tire.pressure.{fl,fr,rl,rr}` | psi | HSCAN · N모드 | HSCAN · N모드 | N모드 |
| `environment.ambient_temperature` | °C | N모드 · HSCAN | HSCAN | N모드 |
| `electrical.battery_soc` | % | HSCAN | HSCAN | HSCAN |
| `electrical.battery_voltage` | V | HSCAN | HSCAN | HSCAN |
| `cluster.average_fuel_economy` | km/L | HSCAN | — | — |
| `cluster.range` | km | HSCAN | — | — |

- 두 경로가 적힌 신호는 유효한 HSCAN 값을 먼저 쓴다. JS의 `vehicle.speed`는 예외로 MICOM이 우선이다.
- JS·JSN의 `vehicle.speed`는 MICOM 정수에 N모드의 속도 단위 정보를 적용한 값이다. JSN은 단위 정보를 받기 전에는 유효한 값이 없다.
- JS는 단위 정보를 받기 전에도 속도를 제공한다. 차량이 이 정보를 외기온이나 단위가 바뀔 때만 보내기 때문이다. 같은 세션에서 마지막으로 받은 단위를 쓰고, 받은 적이 없으면 km/h로 본다. 이때 상태는 `AVAILABLE`이고 `getDetail()`은 `JsApi.DETAIL_UNIT_ASSUMED`(`"UNIT_ASSUMED"`)다. 실제 단위가 오면 유효한 현재 속도를 수신 시각은 그대로 두고 그 단위로 다시 계산하며 `getDetail()`은 `null`이 된다. 형식이 잘못된 단위 정보를 받으면 가정하지 않고 다음 정상 정보까지 속도를 비운다. 점화가 바뀌면 다시 가정한 단위로 시작한다. 마지막 단위는 세션을 닫으면 사라진다. 호스트 시험과 2026-12-25 실차 기록 재생으로 확인했고, 고친 라이브러리의 실차 실행은 미확인이다.
- JS의 MICOM은 속도 숫자가 바뀔 때만 알리므로 정속이나 정차에서는 2초 만료가 생긴다. MICOM이 1초 넘게 조용하면 계기판이 약 0.1초마다 내보내는 HSCAN `0x02` 레코드로 확인한다. 둘의 차이가 2 km/h 이하면 MICOM의 마지막 숫자를 그대로 유지하고, 더 크거나 정차(0)이거나 MICOM을 받은 적이 없으면 `0x02` 값(0.5 km/h 단위)을 쓴다. 이때 `getSourceId()`는 `cluster.speed`이고 `UNIT_ASSUMED`는 붙지 않는다. km/h 표시만 대조했으므로 mph 표시에서는 쓰지 않는다. 배치는 공개 자료 opendbc `hyundai_can.dbc`의 `CLU11`과 같다. 2026-12-25 실차 기록 3개에서 MICOM과의 차이는 표본의 98% 이상이 1 km/h 이하였고, 기록을 다시 해석했을 때 속도가 유효한 시간은 55%에서 100%로 늘었다(기록이 빠진 구간 제외). 고친 라이브러리의 실차 실행은 미확인이다.
- JS의 `environment.ambient_temperature`는 점화 뒤 첫 N모드 단위 정보가 올 때까지만 HSCAN `0x14`의 외기온(0.5°C 단위, opendbc `FATC11` 배치)을 쓴다. 이때 `getSourceId()`는 `climate.ambient`다. 단위 정보가 오면 그 값으로 바뀌고 다시 돌아가지 않는다. 2026-12-25 실차 기록에서 단위 정보를 받은 7번 모두 두 값의 차이가 1°C 이하였으며, 외기온 5~6°C에서만 확인했다.
- `chassis.{tcs,esc,abs}_state`는 JSN, `chassis.tcs_enabled`·`esc_enabled`·`abs_warning`은 JS·PD 후보다. 이름이 비슷하지만 서로 대신하지 않는다.
- `chassis.steering_angle`은 화면에 표시하는 방향의 값이다. 차량이 보낸 원시 부호를 뒤집은 결과이므로 앱에서 다시 뒤집지 않는다. 0은 부호 없는 0이다. 좌우 대응은 Dashboard가 운전자 보고에 맞춰 정한 규칙이며 차종별 실차 대조는 하지 않았다.
- `engine.power`, `engine.torque`, `engine.boost`, 기어 조합, 시험 연비처럼 여러 입력을 합친 값의 수신 시각은 가장 오래된 입력의 시각이다. 만료도 그 시각부터 센다. 직전에 거부된 입력보다 앞선 시각이 올 수 있다.
- e-LSD 신호는 근거가 없어 제공하지 않는다.

### 변속 단과 셀렉터

`transmission.selector`는 `P`, `R`, `N`, `D`, `M` 중 하나인 문자열, `transmission.gear`는 1~7의 정수다. 함께 표시할 때는 [`getSignals`](#vehiclesession)로 한 번에 읽는다.

| 셀렉터 | 기어 | 의미 |
|---|---|---|
| `P`, `R`, `N` | `null` | 전진 단수가 없다. 셀렉터가 바뀌는 순간 두 경로의 기어를 모두 비운다. |
| `D`, `M` | 1~7 | 같은 셀렉터 구간에서 받은 단수 |
| `D`, `M` | `null` | 셀렉터만 확인됐다. HSCAN의 이전 단수는 비운다. |
| `null` | 1~7 | N모드 경로의 단수만 있다. 셀렉터는 추측하지 않는다. |
| `null` | `null` | 받은 값이 없거나 알 수 없는 값이다. |

같은 셀렉터가 반복 수신돼도 오래된 단수의 수신 시각은 갱신되지 않는다. 후방 카메라 화면이 켜지면 기어를 비우고, 새 기어를 받아야 다시 채운다.

### 후방 카메라 화면

`vehicle.rear_view`는 `Boolean`이다. `getRawValue()`에는 OEM이 보낸 정수가 들어 있고, 1 또는 3이면 `true`다. 이 판정은 Dashboard에서 쓰던 규칙이며 각 정수의 의미는 실차에서 확인하지 않았다. OEM은 화면이 바뀔 때만 알리므로 시간 만료가 없고 점화가 바뀌어도 유지한다. 첫 변경 전에는 `NOT_RECEIVED`다. `NOT_RECEIVED`를 꺼짐으로 해석하지 않는다.

### JS 전용 추가 신호

JS 프로필은 위 목록에 더해 다음 신호를 지원 후보로 선언한다. 호스트 Fake 검사로 확인한 범위이며 현행 HMD5의 권한·ABI와 Android 런타임, 실차 수신은 확인하지 않았다.

| 신호 ID | 단위 | 설명 |
|---|---|---|
| `experimental.fuel_economy` | km/L | JS 시험 연비. 계기판 연비와 다른 후보 계산이며 입력 시각 기준 2초 만료. 누적 거리 0.5 km와 연료 0.01 L를 모두 넘기 전에는 `NOT_RECEIVED`다. 가정한 단위의 속도도 계산에 쓰고, 실제 단위가 다르면 누적을 새로 시작한다. 이름과 값의 의미는 실험 단계 |
| `transmission.type` | 없음 | 변속기 종류. 값은 `DCT`, `MANUAL`, `UNKNOWN` 문자열이다. `Settings`의 명시 값이 우선이고 `AUTO`이면 관찰로 DCT만 추정하며, 추정하지 못하면 `UNKNOWN`이다(자동 추정은 `MANUAL`을 내지 않는다) |
| `transmission.dct_temperature.odd`, `.even` | °C | DCT 클러치 온도. `Settings.withDctTemperatureEnabled(true)`이고 변속기 종류가 DCT일 때만 요청을 보낸다. 만료 5초 |

#### 2026-12-25 실차 기록으로 찾은 신호

모두 HSCAN으로 이미 들어오는 레코드를 읽으며 차량에 새로 요청하지 않는다. 배치의 출처는 공개 자료 [opendbc `hyundai_can.dbc`](https://github.com/commaai/opendbc)이고, 실차 추적 기록 4개를 다시 해석해 대조했다. 고친 라이브러리의 실차 실행은 미확인이다.

| 신호 ID | 타입 · 단위 | 레코드 | 설명과 대조 결과 |
|---|---|---|---|
| `body.turn_signal.left`, `body.turn_signal.right` | `Boolean` | `0x01` CGW1 | 방향지시등. 램프 비트는 약 0.7초 주기로 깜빡이므로 마지막으로 켜진 뒤 1초까지 `true`를 유지한다. 앱에서 깜빡임을 그리려면 직접 만든다. 저속에서 켠 방향과 이어진 핸들 방향이 같았다. 비상등은 확인하지 않았다 |
| `body.parking_brake` | `Boolean` | `0x01` CGW1 | 주차 브레이크. `0x1b`의 `PBRAKE_ACT`와 전환 순간의 표본 1개를 빼고 모두 일치했다 |
| `driver.brake_pedal` | `Boolean` | `0x1b` TCS13 | 브레이크 밟음. 브레이크 압력 1 bar 초과와 표본의 99% 이상 일치했다 |
| `vehicle.odometer` | `Float` · km | `0x03` CLU12 | 누적거리, 0.1 km 단위. 늘어난 거리는 계기판 속도를 적분한 거리보다 3~7% 작았다. 계기판 숫자와 직접 비교하지는 않았다 |
| `chassis.yaw_rate` | `Float` · °/s | `0x13` ESP12 | 차체가 도는 속도. 부호는 `chassis.steering_angle`과 같아 왼쪽이 음수, 오른쪽이 양수다(차량 원본은 반대). 서 있을 때도 약 +0.5가 나오며 보정하지 않는다 |
| `experimental.battery_current` | `Float` · A | `0x00` BAT11 | **시험값.** 배터리 전류. 양수가 충전이다. 시동을 걸 때는 -100 A에서 멈춰 실제 값이 더 클 수 있다 |
| `experimental.battery_temperature` | `Float` · °C | `0x00` BAT11 | **시험값.** 배터리 센서 온도. 기록에서는 15.5~16.5°C였고 다른 온도와 비교하지 못했다 |

JS의 `electrical.battery_soc`도 **시험값**이다. 이 차는 `0x00`의 마지막 두 바이트를 모두 `FF`(정보 없음)로 보내는데, 예전에는 그 안의 비트를 센서 오류로 읽어 충전율을 버렸다. 이제 둘 다 `FF`인 경우만 오류로 보지 않는다. 기록에서는 주행하는 동안 44%에서 55%까지 올랐고, 전류를 적분한 충전량과 방향이 맞았다. 계측기로 비교한 값은 아니다. 세 신호 모두 `getDetail()`이 `JsApi.DETAIL_EXPERIMENTAL`(`"EXPERIMENTAL"`)이다.

DCT 온도 요청은 기본 꺼짐이다. 끄거나 조건이 깨지면 중지하고 리스너를 해제한다. 시프트 가이드는 API 신호가 아니라 앱이 `engine.rpm`, `vehicle.speed`, `transmission.gear`와 수신 시각으로 계산한다.

### 휴대전화 상태

JS만 지원한다. 블루투스 핸즈프리(HFP)로 연결된 휴대전화가 차량에 알린 값을 순정 Bluetooth 앱의 방송에서 읽는다. 앱 manifest에 `android.permission.BLUETOOTH`가 필요하다. 권한이 없으면 연결 해제를 알 수 없으므로 아래 신호를 모두 제공하지 않는다.

| 신호 ID | 타입 | 설명 |
|---|---|---|
| `phone.connected` | `Boolean` | 핸즈프리 연결 여부. 첫 응답 전에는 `NOT_RECEIVED` |
| `phone.battery_level` | `Integer` | 배터리 0~5 단계. 퍼센트가 아니다. |
| `phone.signal_level` | `Integer` | 이동통신 신호 0~5 단계. 통신 서비스가 없을 때도 0이다. |
| `phone.carrier` | `String` | 통신사 이름. 휴대전화가 보내지 않으면 `NOT_RECEIVED` |

- 값은 바뀔 때만 오므로 시간 만료가 없다. 점화가 바뀌어도 유지하고, 연결이 끊기거나 블루투스가 꺼지면 비운다.
- 세션을 열 때 순정 전화 앱과 같은 조회 방송 두 개를 보내 이미 연결된 휴대전화의 현재값을 받는다. 차량 통신망으로 보내는 것은 없다.
- 범위 밖의 값은 `NOT_RECEIVED`이며 받은 정수는 `getRawValue()`에 남는다.
- 휴대전화 상태는 추적 파일에 기록하지 않는다.
- 현행 HMD5 이미지의 코드와 호스트 검사로 확인했다. 실차 수신과 CarPlay·Android Auto 사용 중의 동작은 확인하지 않았다.

## 설정과 단위

`Settings.profileDefaults(boolean rawEnabled)`는 차종별 만료 정책을 선택한다. JS는 일반 신호에 2초, 오일·냉각수·흡기 온도와 배터리·계기판 신호 등에 60초를 적용하고 외기온·타이어 공기압에는 시간 만료를 적용하지 않는다. PD와 JSN의 기본 만료는 60초다. 점화 및 연결 상태의 갱신은 이벤트에 따른다.

`Settings.withDctTemperatureEnabled(boolean)`은 DCT 온도 요청을 켜거나 끈다(기본 꺼짐). `Settings.withTransmissionType(TransmissionType)`은 `AUTO`(기본), `DCT`, `MANUAL` 중 하나를 지정하며 `null`이면 `IllegalArgumentException`이다. 둘 다 `updateSettings`로 실행 중에 바꿀 수 있다.

`Settings.withUnit(String baseUnit, String displayUnit)`은 단위 설정을 바꾼 새 객체를 반환한다. 설정 교체 시 다음 조회와 구독 이벤트에 새 표시 단위를 쓰며 수신 시각은 유지한다. 원시 수집이 꺼지면 세션에 보관한 원시 표본을 비운다.

`org.jsapi.plugin.Units.convert(double value, String from, String to)`는 아래 방향으로 변환한다. 같은 단위는 입력값을 반환한다. 지원하지 않는 조합이나 `null` 단위는 `IllegalArgumentException`을 던진다. `0 km/L`에서 `L/100km`로 변환하면 `null`을 반환한다.

| 기본 단위 | 선택 가능한 표시 단위 |
|---|---|
| `km/h` | `mph` |
| `km` | `mi` |
| `°C` | `°F` |
| `psi`, `bar` | 각각 `kPa` 또는 상대 단위 |
| `N·m` | `kgf·m`, `lb·ft` |
| `PS` | `hp`, `kW` |
| `km/L` | `L/100km`, `mpg(US)` |

## 원시 데이터

| 메서드 | 반환값과 동작 |
|---|---|
| `List<RawSnapshot> getRawSnapshot()` | 출처·종류별 최신 원시 표본 목록. 현재 보관 중인 표본이 없으면 빈 목록이다. |
| `RawSnapshot getRawSnapshot(String source, String kind)` | 한 항목의 최신 표본. 해당 항목이 없으면 `null`이다. |
| `Subscription subscribeRaw(RawListener listener)` | 구독 이후 수신한 원시 표본을 `onRaw(RawSnapshot)`으로 전달한다. 큐 초과 시 누락될 수 있다. |

`RawSnapshot`은 `getSource()`, `getKind()`, `getTimestampMillis()`, `getPayload()`를 제공한다. `getPayload()`는 바이트 배열의 복사본을 반환한다. 새 입력이 들어오면 동일한 출처·종류의 이전 항목을 교체한다. 파일 포맷과 저장 절차는 [테스터 디버깅 가이드](vehicle_plugin_debugging.md)를 참고한다.
