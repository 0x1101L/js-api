# MICOM 읽기 프로토타입

> **HMD5 기준 (2026-11-26):** 이 모듈의 서비스·메서드 계약과 callback은 이전 정적 분석에서 유래한 후보이며, 현재 HMD5 이미지에서 ABI·권한·입력은 확인되지 않았다. 호스트/Fake 결과는 이 경계를 바꾸지 않는다. [현행 기준 명세](../../@memory/10_specification/current_hmd5_baseline_2026-11-26.md)

이 API 17용 모듈은 MICOM 시스템 서비스 후보에서 속도를 한 번 읽고, 속도·기어·주차 상태 변화를 관찰하는 시제품이다. 사용한 메서드 계약은 과거 비교 추출물에서 복원했으며 HMD5 이미지의 현재 ABI와 같은지 확인되지 않았다. 차량 제어, 진단 요청, CAN 쓰기, 파일 저장, 자동 실행 기능은 넣지 않았다.

## 소비 앱 연동

API 17 Java 7 JAR은 [micom-read-20261123.jar](artifacts/micom-read-20261123.jar)이며 SHA-256은 `d25f2942a66feb53cd8c1292d1203effa995c842813aa9fb0efc55a546a2b39c`다. 점화·속도 API와 예외 타입이 들어 있다. JAR에 OEM stub과 Android SDK 클래스는 포함되지 않으며, 대상 환경에서 실제 automotive 공유 라이브러리를 제공해야 한다. 소비 앱의 manifest에는 이 모듈의 `AndroidManifest.xml`에 있는 `uses-library` 선언을 병합한다. 일반 앱의 서비스 접근과 실제 라이브러리 제공 여부는 확인되지 않았다.

같은 산출물을 다시 만들 때는 기존 파일이 없는 출력 경로를 지정한다. 상위 폴더는 미리 존재해야 한다. 빌드 호스트에는 JDK 17과 Android API 17 플랫폼이 필요하다.

```sh
sh probes/micom-read/build.sh /path/to/app/libs/micom-read.jar
```

소비 코드는 이 JAR의 공개 API만 컴파일하면 된다. 컴파일용 OEM stub은 라이브러리 빌드 내부에서 사용하고 앱에 포함하지 않는다. [HSCAN 읽기 JAR](../hscan-read/README.md)과 함께 쓰는 소비 코드를 API 17 대상으로 컴파일하고, 패키징된 두 JAR과 가짜 OEM 클래스로 속도 조회 및 점화·속도 관찰을 검사했다. HSCAN의 float 조회와 MICOM의 정수 콜백은 별도 출처로 유지한다.

## 점화 콜백 관찰

`IgnitionObserver`는 JS V119 다운로드 메뉴의 `VehicleInfoManager.getService(BCM_SERVICE)`, `BCMManager.addPowerListener`·`removePowerListener` 호출과 `BCMPowerListener.onIgnitionChanged(boolean)` 콜백을 사용한다. 관리자의 `getInstance(Context)`는 JS 공조 앱 호출에서 확인했다. [다운로드 메뉴 발췌](../../evidence/js_downloadmenu_ignition_2026-11-22.txt), [공조 앱 발췌](../../evidence/js_climate_lifecycle_2026-11-22.txt). 서명은 컴파일용 대역에만 정의하며 실제 OEM 구현과 앱 접근 권한은 확인되지 않았다.

호출자는 `IgnitionObserver(context, callback)`을 만들고 `start()`로 등록한다. 콜백은 OEM이 전달한 boolean을 그대로 받는다. `getLastValue()`는 이 인스턴스가 아직 콜백을 받지 않았을 때 null을 반환하고, 수신 후 마지막 boolean을 반환한다. 콜백 수신 시각이나 차량 신호 최신성은 제공하지 않는다. `close()`는 후속 콜백을 무시하고 해제를 요청한다. 해제 호출이 예외를 던지면 `CALL_FAILED`를 반환하며 `close()`로 재시도할 수 있다. 이미 실행 중인 콜백은 종료 후에도 마저 실행될 수 있다.

두 observer는 OEM 등록·해제 호출 동안 클라이언트 잠금을 보유하지 않는다. 등록이 진행 중일 때 `close()`는 콜백 전달을 중단하고 반환하며, 진행 중인 `start()`가 등록 호출이 끝난 뒤 해제를 수행한다. 그 해제에 실패하면 `start()`가 오류를 반환하고 이후 `close()`로 해제를 재시도할 수 있다. 이미 해제가 진행 중인 다른 `close()`도 대기하지 않고 반환한다. 따라서 이러한 동시 호출의 반환 자체로 해제 완료를 판단하지 않는다. 등록 중 중복 `start()`는 `CALL_FAILED`를 반환한다.

등록 호출이 반환되거나 첫 콜백이 왔다는 사실은 원격 등록이나 차량 신호 수신을 보장하지 않는다. 비교 시스템에서는 초기 캐시가 콜백될 수 있지만 이는 그 출처의 동작이다. 현재 HMD5의 초기 전달·호출 ABI·권한은 확인되지 않았고, 별도 runtime 표본은 그 출처와 시험 조건에 귀속해 해석해야 한다. 콜백 스레드는 OEM 구현에 따르므로 호출자는 UI 스레드 전달과 긴 작업 처리를 직접 정한다. 이 API는 엔진 가동 여부를 판정하지 않는다.

```java
IgnitionObserver observer = new IgnitionObserver(context, new IgnitionObserver.Callback() {
    public void onIgnitionChanged(boolean ignition) {
        // 전달된 원값을 소비한다.
    }
});
observer.start();
// 더 이상 관찰하지 않을 때 observer.close()를 호출한다.
```

클라이언트는 생성 시 서비스를 찾는다. 서비스가 없으면 초기화가 실패한다. 속도 조회는 서비스 캐시의 값 하나를 반환하며, OEM getter가 Binder 오류 때 -1을 반환하므로 음수는 유효한 값으로 처리하지 않는다. 비교 시스템에서는 캐시가 0으로 초기화되고 listener 등록 직후에도 현재 캐시를 callback하므로, 0은 정차일 수도 있고 초기값 또는 아직 확인되지 않은 값일 수도 있다. 비교 payload에서 숫자로 바꾸는 위치는 확인했지만 단위와 스케일, 보유 JS 차량에서의 최신성은 확인되지 않았다. 따라서 `speedKmh` 이름과 `available=true`를 km/h 단위 또는 새 신호 수신의 증거로 해석하면 안 된다. callback은 OEM 매니저가 메인 Looper로 전달하므로 오래 걸리는 작업은 별도 실행기로 넘겨야 한다. 자세한 코드 경로는 [MICOM 속도 이벤트 조사](../../evidence/micom_speed_event_origin_2026-11-22.md)를 참고한다.

OEM 매니저는 listener 등록·해제 중 RemoteException이 생겨도 호출자에게 다시 던지지 않고 로그만 남긴다. 비교 코드에서는 proxy를 원격 등록보다 먼저 저장해, 등록 실패 뒤 같은 manager에서 반복 등록을 요청해도 재시도하지 않을 가능성이 있다. 따라서 start가 반환된 것만으로 시스템 서비스 등록을 확정할 수 없다. callback이 오지 않는 경우 서비스 접근 거부, 서비스 미등록, 신호 미갱신을 이 API만으로 구분할 수 없다. 이는 비교 이미지의 정적 분석이며 보유 JS에서 재현한 오류는 아니다. close 뒤 이미 대기 중이던 callback은 클라이언트에서 무시한다.

비교 시스템 이미지의 권한 XML은 automotive 공유 라이브러리를 등록하고, 클래스 구현은 짝을 이루는 ODEX에 있다. 이 등록이 JS 실차에도 같은지 확인되지 않았다. 호스트 컴파일용 stub은 복원된 메서드 선언만 포함한다. 빌드 스크립트는 임시 stub으로 클라이언트를 컴파일하고 검사 스크립트는 JAR에 OEM package가 없는지 확인한다. AndroidManifest.xml은 대상 런타임에 automotive 공유 라이브러리가 제공되어야 함을 선언한다.

## 속도 사용 시 구분할 점

조회 결과의 `available`은 이 프로토타입에서 반환 정수가 0 이상인지 나타낸다. 예를 들어 0을 읽으면 `available=true`여도 비교 시스템의 초기 기본값과 실제 정차를 이 값만으로 구분할 수 없다. `speedKmh`는 기존 필드 이름이며 단위가 검증됐다는 뜻이 아니다. 비교 매니저는 원격 조회 예외 때 -1을 반환하지만, 다른 실패나 유효성 문제를 전부 이 값으로 표현한다고 확인한 것은 아니다.

속도 콜백은 정수 하나만 전달한다. 등록 직후 저장된 값인지 이후 신호 변화인지, 어느 시각에 차량에서 수신했는지, 값의 스케일이 무엇인지는 콜백 인자에 담기지 않는다. 프로토타입도 이 정보를 추가로 확인하지 않는다. 화면이나 다른 모듈은 최신 수신 시간·확정 단위가 필요한 경우 별도의 검증된 근거가 나올 때까지 이를 미확인 상태로 취급해야 한다. 초기 콜백이 오지 않아도 등록 실패 또는 실제 신호 부재라고 단정할 수 없다. [속도 처리 근거](../../evidence/micom_speed_event_origin_2026-11-22.md#초기-속도-0과-리스너-초기-전달의-조건), [매니저 전달 발췌](../../evidence/compare_speed_wrapper_delivery_excerpts_2026-11-22.txt).

`getLastSpeedRaw()`는 해당 클라이언트가 속도 콜백을 아직 받지 않았으면 null, 받았다면 마지막 정수 원값을 반환한다. getter의 캐시와 별개이며 음수도 변환하지 않는다. 종료 후에는 종료 전에 받은 마지막 값을 유지한다. 콜백을 받은 사실만으로 단위, 유효성이나 최신성을 판단할 수 없다.

## 호스트 검사

프로젝트 루트에서 실행한다.

    sh probes/micom-read/check.sh

검사는 Android API 17 SDK를 대상으로 Java 7 바이트코드와 점화·속도 API 소비 코드를 컴파일한다. 가짜 관리자에서 점화 boolean 전달, 초기 미수신, 등록 중 종료, 부분 등록 정리, 해제 재시도와 속도 리스너의 종료 경로를 확인한다. 등록·해제 중 다른 스레드의 콜백을 기다리는 가짜 관리자와 등록 중 별도 스레드의 종료 경합도 유한 시간 안에 검사한다. 이는 가짜 관리자의 동작이며 실제 OEM 스레드 동작과 동일하다는 근거는 아니다.

Android Build Tools의 `d8`, `aapt`, `dexdump`가 있으면 기존 소비 코드와 HSCAN·MICOM JAR로 임시 비서명 APK도 만든다. API 17용 DEX 035, 소비 코드와 두 클라이언트 클래스의 포함, OEM·Android 구현 클래스의 제외, 두 모듈 manifest와 fixture 선언의 일치, 패키징된 필수 공유 라이브러리·권한·최소 SDK 선언을 확인한다. APK는 검사 종료 시 삭제한다. 도구가 없으면 해당 패키징 검사만 건너뛰며 결과에 생략이 표시된다. 이 확인은 각 manifest 선언을 수동으로 합친 fixture에 대한 것이며 Android Gradle manifest merger 실행은 포함하지 않는다. APK 서명·설치, automotive 라이브러리 classloader 연결, Binder 권한, 실제 getter 결과와 callback은 확인하지 않는다.

## 사용할 때

앱은 사용자 기능이 시작될 때 MicomReadClient를 만들고 start를 호출한다. 화면을 떠나거나 기능을 끝낼 때 close를 호출한다. SpeedReading.available=false이면 속도값을 현재값으로 표시하지 않는다. gear와 parking callback 값은 이 프로토타입에서 원시 정수·불리언으로 전달하며, 차종별 상태표가 대조되기 전에는 사람이 읽는 이름으로 바꾸지 않는다. 비교 시스템 구현에서는 알 수 없는 기어값을 D 코드로 대체하고, 초기 기어 캐시가 255일 수 있다. 주차 boolean은 주차 브레이크 상태로 처리되므로 P단 또는 완전 정차와 혼동하지 않는다. 이 비교 규칙과 한계는 [MICOM 이벤트 경로 기록](../../evidence/micom_speed_event_origin_2026-11-22.md)에 있다.
