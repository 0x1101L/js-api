# 앱에서 차량 데이터 플러그인 사용하기

Android 4.2.2 / API 17 앱에서 JS·PD·JSN의 차량 데이터를 같은 인터페이스로 읽고 구독할 수 있다. 다음 명령은 저장소에서 플러그인 JAR를 빌드하고, 그 JAR만 참조하는 외부 앱 예제를 API 17로 컴파일한다.

```sh
sh library/vehicle-api-integration/build-sdk.sh build/artifacts/js-api-plugin-api17.jar --plugin-only
```

소비 앱은 기기에서 제공하는 OEM 라이브러리와 권한을 사용한다. 예를 들어 MICOM·N모드 경로의 `automotive` 공유 라이브러리 선언은 Tester manifest를 참고한다. 휴대전화 상태(`phone.*`)를 쓰려면 `<uses-permission android:name="android.permission.BLUETOOTH" />`를 선언한다. 일반 앱에 허용되는 OEM 권한과 차량별 수신 여부는 별도 검증 항목이다. JAR에는 Android framework와 OEM 컴파일 스텁이 포함되지 않는다.

## 차량과 신호 선택

```java
import org.jsapi.core.SignalReading;
import org.jsapi.core.Subscription;
import org.jsapi.integration.plugin.JsApi;
import org.jsapi.plugin.VehicleSession;
import org.jsapi.plugin.VehicleType;

VehicleSession.Settings settings = VehicleSession.Settings.profileDefaults(false);
VehicleSession session = JsApi.open(context, VehicleType.JS_KR, settings);
Subscription status = session.subscribeStatus(new VehicleSession.StatusListener() {
    public void onStatus(VehicleSession.Status update) {
        // update.getMode(), update.getReason()을 앱 상태에 반영한다.
    }
});
Subscription speed = session.subscribeSignal("vehicle.speed", new VehicleSession.SignalListener() {
    public void onSignal(SignalReading<?> reading) {
        // getState(), getValue(), getUnit(), getSourceId(), getReceivedAtMillis()를 사용한다.
    }
});

// 설정 화면에서 mph를 선택한 경우
session.updateSettings(settings.withUnit("km/h", "mph"));

// 화면을 떠나거나 소비를 종료할 때
speed.close();
status.close();
session.close();
```

### 화면을 주기적으로 그리는 앱

화면을 일정 간격으로 그린다면 구독 대신 한 번에 읽는 편이 단순하다. 한 번의 호출은 같은 순간의 값을 돌려주므로 셀렉터와 기어처럼 짝을 이루는 신호가 어긋나지 않고, 콜백 큐의 누락이나 스레드 전환도 없다.

```java
private static final List<String> IDS = Arrays.asList(
        "vehicle.ignition", "vehicle.speed", "transmission.selector", "transmission.gear");

// 메인 스레드의 Handler에서 약 100ms마다
Map<String, SignalReading<?>> now = session.getSignals(IDS);
Object selector = now.get("transmission.selector").getValue();
Object gear = now.get("transmission.gear").getValue();
```

읽는 간격 사이에 지나간 값은 보이지 않는다. 모든 변경이 필요하면 구독이나 원시 이벤트를 쓴다.

### 화면 수명주기

`onResume`에서 열고 `onPause`에서 닫는다. `open`은 연결을 기다리지 않고 반환하며, 헤드유닛 부팅 직후처럼 OEM 서비스가 늦게 뜨는 경우 라이브러리가 다시 등록을 시도한다. 닫은 세션은 다시 쓸 수 없으므로 새로 연다. 닫은 직후 다른 수집 코드로 바꾼다면 `isTerminated()`가 `true`가 될 때까지 짧은 간격으로 확인한 뒤 시작한다. 메인 스레드를 막지 말고 시간 제한을 둔다. 앱이 보관하던 값은 `vehicle.ignition`의 값이 바뀔 때 비운다. 점화를 아직 받지 못한 상태는 꺼짐이 아니다.

### 앱 빌드에 넣기

JAR는 앱 프로세스 안에서 동작하며 별도 앱이나 서비스 설치가 필요 없다. javac의 클래스 경로와 D8 입력 양쪽에 JAR를 넣는다. D8이 `com.hkmc...` 형식을 찾지 못한다는 경고를 낼 수 있다. 이 클래스들은 기기가 제공하므로 앱에 넣지 않는다. 같은 소스로 다시 빌드해도 JAR의 해시는 달라지므로 앱 저장소에는 받은 JAR 파일의 SHA-256을 기록한다.

## 상태 읽기

`JsApi.open`은 지정한 enum과 기기 정보를 비교하고 수집 세션을 시작한다. `NORMAL`은 기본 기기 정보가 일치했다는 뜻이다. 차량별 해석은 점화 ON 확인 후 시작한다. 신호가 읽히는지는 각 신호의 상태로 확인한다. `LIMITED`이면 `getStatus().getReason()`을 확인한다. 제한 모드에서는 원시 수집을 켜거나 차종 독립 조회를 사용할 수 있다.

`getSignal(id)`와 구독 이벤트에서 `getValue() == null`이면 `getState()`로 미지원, 미수신, 만료, 오류 등을 구분한다. 유효한 `0`과 `false`도 있을 수 있다. 필요할 때 `getLastValid(id)`로 마지막 유효 표본을 확인한다. 차량이 잘못된 표본(범위 밖, 단위 정보 오류 등)을 보내면 해당 수신 경로의 현재값은 즉시 사용할 수 없음으로 바뀌고, 마지막 정상 표본은 `getLastValid(id)`로 확인한다. 같은 신호를 받는 다른 경로에 유효한 값이 있으면 세션이 그 값을 선택할 수 있다. `getBaseSignal(id)`는 표시 단위 변환 전 값을 제공한다. 수신 시각은 `elapsedRealtime()` 기준으로 해석한다.

JS의 `vehicle.speed`는 차량이 속도 단위를 알려 주기 전에도 값을 낸다. 이때는 마지막으로 받은 단위(처음에는 km/h)로 계산하며 `JsApi.DETAIL_UNIT_ASSUMED.equals(reading.getDetail())`이 참이다. 보통은 그대로 표시하고, 확인된 단위만 써야 하는 기능에서는 이 값을 제외한다. 실제 단위가 오면 라이브러리가 새 값으로 알린다. 정속 주행이나 정차에서 MICOM이 조용할 때는 계기판 HSCAN 레코드로 값을 확인하거나 대신하며, 출처가 `cluster.speed`로 바뀐다. 앱이 따로 처리할 것은 없다.

`getSupportedSignals()`는 선택된 프로필에서 플러그인이 후보로 선언한 ID를 반환한다. 환경·전기·운전자·차체 신호도 포함되며 차종별 목록과 입력 경로는 [API 레퍼런스의 프로필별 신호 표](vehicle_plugin_reference.md#프로필별-신호-목록)를 확인한다. 목록에 있어도 접근 권한이나 입력이 없으면 값은 미수신·오류 상태일 수 있다. 현행 HMD5에서 OEM 권한과 실제 수신은 아직 확인되지 않았다.

같은 신호에 유효한 HSCAN 값이 있으면 해당 값을 사용한다. HSCAN 값이 없으면 나머지 출처의 최신 유효값으로 전환하고, HSCAN이 다시 들어오면 복귀한다. Android 세션의 콜백은 별도 단일 작업 스레드에서 전달된다. 앱이 이벤트를 처리하는 속도보다 수신이 빠르면 오래된 미전달 이벤트가 빠질 수 있다. 최신 상태는 조회 API에서 확인하고 화면 갱신은 UI 스레드로 전달한다. 메서드별 인수·반환값·예외는 [API 레퍼런스](vehicle_plugin_reference.md)를 참고한다. 구현과 실차 검증 범위는 [플러그인 전환 계획](../@memory/11_plan/plan_2026-12-08_public_plugin.md)을 참고한다.
