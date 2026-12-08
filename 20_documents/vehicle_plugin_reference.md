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
| `SignalReading<?> getBaseSignal(String id)` | 같은 신호를 표시 단위 변환 전 값으로 반환한다. |
| `SignalReading<?> getLastValid(String id)` | 보관 중인 마지막 유효 표본을 기본 단위로 반환한다. 표본이 없거나 초기화됐으면 `null`이다. |
| `Subscription subscribeSignal(String id, SignalListener listener)` | 신청 시점의 현재값을 큐에 넣고 이후 선택한 값의 변경을 전달한다. |
| `Subscription subscribeStatus(StatusListener listener)` | 신청 시점의 상태를 큐에 넣고 이후 플러그인 상태 변경을 전달한다. |
| `Settings getSettings()` / `void updateSettings(Settings value)` | 설정을 읽거나 불변 설정 객체 전체를 교체한다. |
| `void close()` / `boolean isClosed()` | 수집을 닫고 저장된 원시값과 구독을 정리한다. `close()`는 여러 번 호출할 수 있다. |

`SignalListener.onSignal(SignalReading<?> reading)`과 `StatusListener.onStatus(Status status)`는 Android 세션의 작업 스레드에서 실행된다. UI 갱신은 메인 스레드로 넘긴다. 콜백 큐가 가득 차면 오래된 미전달 이벤트가 빠질 수 있다. 현재값이 필요하면 조회 메서드를 사용한다.

`org.jsapi.core.Subscription.close()`는 해당 구독을 해제한다. 이미 실행 중인 콜백은 마칠 수 있으므로 화면이나 세션을 교체했다면 콜백이 어느 세션에서 왔는지 확인한다. 세션 종료 후 신호·원시값 조회, 구독, 설정 변경은 `IllegalStateException`을 던진다. 빈 신호 ID, `null` 리스너, `null` 설정은 `IllegalArgumentException`의 원인이 된다.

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
| `getErrorCode()` / `getDetail()` | 제공 가능한 오류 코드와 보조 설명. 없으면 `null`이다. |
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
| `hscan.connection` | `Boolean` | HSCAN 연결 성공 시 `true`. 실패 시 값은 `null`이다. |

## 설정과 단위

`Settings.profileDefaults(boolean rawEnabled)`는 차종별 만료 정책을 선택한다. JS는 일반 신호에 2초, 오일·냉각수·흡기 온도와 배터리·계기판 신호 등에 60초를 적용하고 외기온·타이어 공기압에는 시간 만료를 적용하지 않는다. PD와 JSN의 기본 만료는 60초다. 점화 및 연결 상태의 갱신은 이벤트에 따른다.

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
