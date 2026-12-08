# HSCAN 읽기 프로토타입

> **HMD5 기준 (2026-11-26):** 이 문서의 getter·callback 설명은 과거 앱/라이브러리 분석 출처를 기록한다. 현재 HMD5 이미지에서 호출 ABI, 권한, 입력과 값 의미가 확인되지 않은 항목은 현행 지원 계약이 아니라 미확인 후보로 유지한다. [현행 기준 명세](../../10_specification/current_hmd5_baseline_2026-11-26.md)

JS 앱 증거에 있는 HSCAN 속도·주행거리·순간 연비 getter와 읽기 전용 상태 값을 대상으로 한 API 17 연결 모듈이다. 동기 adapter getter 여덟 개와 RSS callback 상태 객체에서 `getAbs()Z`, `getTcs()Z`, `getEsp()Z` boolean을 원형 추출하는 helper, MIL callback의 연료 부족·엔진 경고 상태 byte를 관찰하는 API를 제공한다. 대응하는 공유 라이브러리 구현은 JS 제품 설정을 포함한 V141 시스템 추출물에서도 확인했지만, 그 이미지의 기본 빌드 식별자는 HyundaiB라서 JS 실차의 라이브러리와 일치한다고 확인되지는 않았다. adapter getter는 reflection으로 조회하며 RSS helper는 호출자가 이미 받은 상태 객체만 읽는다. MIL observer는 호출자가 얻은 OEM adapter에 리스너를 명시적으로 등록하고 해제한다. 제어, 진단 요청, CAN 신호 쓰기, 파일 저장, 자동 실행은 포함하지 않는다.

`AndroidManifest.xml`은 Android API 17 대상과 `com.hkmc.ext.hcan` 공유 라이브러리 의존성을 적는다. 대상 장치에 이 라이브러리가 없거나 필수 OEM 클래스 의존성을 로드할 수 없는 경우 `LIBRARY_UNAVAILABLE`, HSCAN Binder 서비스가 없으면 `SERVICE_UNAVAILABLE`을 반환한다. 기대한 메서드가 없거나 getter가 숫자가 아닌/null 값을 반환하면 `API_MISMATCH`, getter 호출 중 실패하면 `CALL_FAILED`다. 두 독립 조회는 각자 `HscanReadException`으로 실패를 전달하므로 한 값의 실패가 다른 값 조회를 막지 않는다. 조회 두 건은 한 번의 원자적 표본이 아니므로 값 사이에 갱신 시점 차이가 있을 수 있다. 0 값은 정상값인지 미수신값인지 이 모듈만으로 판정하지 않는다. 묶음 `read()`의 두 getter는 별도 호출이므로 한 원자적 표본이나 동시 시각을 의미하지 않는다. `sampledAtMillis`는 두 호출이 성공해 Snapshot을 만든 호스트 시각이며 개별 차량 신호의 수신 시각이나 신선도를 나타내지 않는다.

## 현재 소비 계약과 근거 수준

공개 독립 adapter getter는 8개다. 표에는 callback 상태 객체용 helper와 별도 listener observer를 표시했다. JS 앱 호출은 정적 근거이며, 구현은 API 17 JAR 소비 컴파일과 fake 검사로 확인한다. 단위·코드 해석, 신선도, 일반 앱의 OEM 라이브러리와 서비스 접근은 실차에서 검증되지 않았다. 일부 호출 근거는 프로젝트 문서에 해시·행 번호만 보존되고 raw 추출물은 임시 위치에 있어, 아래 기록을 원본의 지속적 보존으로 해석하지 않는다.

| 소비 API와 반환형 | JS 앱의 OEM 호출 근거 | 확인하지 못한 의미 |
|---|---|---|
| `readSpeed(context): float` | JS 음악 앱 `getCarSpeed(B)F`, 인자 0; [보존 발췌](../../evidence/js_soundhound_hscan_excerpts_2026-11-22.txt) | 앱이 붙인 km/h 이름과 실제 단위·0/-1 의미 |
| `readOdometer(context): float` | 같은 앱 `getOdometer(B)F`, 인자 1; [보존 발췌](../../evidence/js_soundhound_hscan_excerpts_2026-11-22.txt) | 앱이 붙인 km 이름과 실제 단위·0/-1 의미 |
| `readInstantFuelEconomy(context, unit): float` | 같은 앱 `getCurrentFuelEconomy(B)F`; [단위 선택과 발췌](../../evidence/js_soundhound_hscan_2026-11-22.md) | 앱이 붙인 단위와 실제 환산·0/-1 의미 |
| `readFuelDisplayLevelRaw(context): int` | JS V119 텔레매틱스 `getFuelDispLvl()I`; [기록](../../evidence/hscan_fuel_display_2026-11-22.md) | 숫자별 연료 표시 의미와 13의 원인 |
| `readDistanceEmptyRaw(context): int` | JS V119 텔레매틱스 `getDistanceEmptyInfo()I`; 아래 주행 가능 거리 절의 raw 추출물 해시·행 번호 | 단위·범위 및 오류·미수신 표시 |
| `readGearPositionRaw(context): int` | JS V119 텔레매틱스 `getGearPosition()I`; 아래 기어 위치 절의 raw 추출물 해시·행 번호 | 코드와 실제 기어의 대응 |
| `readEngineRunningTimeRaw(context): long` | JS V119 텔레매틱스 `getEngineRunningTime()J`; 아래 엔진 가동 시간 절의 raw 추출물 해시·행 번호 | 시간 단위·집계·초기화 조건 |
| `readLowFuelWarnRaw(context): byte` | JS V119 텔레매틱스 `getLowFuelWarn()B`; 아래 연료 경고 절의 raw 추출물 해시·행 번호 | 코드와 실제 경고의 대응 |
| `readRssAbsRaw(signalStatus): boolean` | JS V119 `onChangedRSS(HSRSSSignalStatus)`에서 `HSRSSSignalStatus.getAbs()Z`; [저장 발췌](../../evidence/js_rss_signal_excerpts_2026-11-22.md) | boolean의 차량 의미·신선도와 callback 접근성 |
| `readRssTcsRaw(signalStatus): boolean` | 같은 JS callback에서 `HSRSSSignalStatus.getTcs()Z`; [저장 발췌](../../evidence/js_rss_signal_excerpts_2026-11-22.md) | boolean의 차량 의미·신선도와 callback 접근성 |
| `readRssEspRaw(signalStatus): boolean` | 같은 JS callback에서 `HSRSSSignalStatus.getEsp()Z`; [저장 발췌](../../evidence/js_rss_signal_excerpts_2026-11-22.md) | boolean의 차량 의미·신선도와 callback 접근성 |
| `observeLowFuelStatusRaw(...)`, `observeMilStatusesRaw(...)` | JS 음악 앱의 add/remove MIL listener 호출, `onNotiMILStatus(HSMILStatus)V`, `getLowFuelStatus()B`, `getEMSMILStatus()B`; [저장 발췌](../../evidence/js_soundhound_hscan_excerpts_2026-11-22.txt) | listener 전달 성공, raw 코드의 의미·신선도와 일반 앱 접근 |

`readRssAbsRaw`는 JS의 `onChangedRSS(HSRSSSignalStatus)` callback 인자에서 `getAbs()Z`만 호출해 boolean을 변환 없이 반환한다. 이 helper는 callback을 등록하거나 차량 값을 직접 조회하지 않는다. null status는 `IllegalArgumentException`, getter 부재·반환형 불일치는 `API_MISMATCH`, getter 내부 예외는 `CALL_FAILED`다. 이 메서드의 공개 인자는 근거에 나온 OEM `HSRSSSignalStatus` 타입이다. 최소 compile-only signature는 컴파일 때만 쓰며 public JAR에는 포함하지 않는다.

`readRssTcsRaw`도 이미 받은 같은 callback status에서 `getTcs()Z`만 호출해 boolean 원값을 반환한다. callback 등록·polling은 포함하지 않는다. null status는 `IllegalArgumentException`, getter 부재·반환형 불일치는 `API_MISMATCH`, getter 호출 실패는 `CALL_FAILED`다. 차량에서의 boolean 의미나 최신성은 확인하지 않았다.

`readRssEspRaw`는 동일하게 전달된 status에서 `getEsp()Z`만 호출한다. callback을 등록하거나 status를 직접 생성하지 않는다. null status, API 불일치, getter 호출 실패는 각각 `IllegalArgumentException`, `API_MISMATCH`, `CALL_FAILED`로 전달된다. boolean의 차량 의미와 최신성은 미확인이다.

`observeLowFuelStatusRaw`는 이미 소비 앱이 얻은 OEM `TM_HSCANAdapter`를 사용하며 기존 단일 callback 호출형을 유지한다. 이 observer는 엔진 MIL getter를 호출하지 않는다. `observeMilStatusesRaw`는 같은 listener에서 소비되는 연료 부족과 엔진 MIL 상태를 모두 전달하고 두 callback을 모두 요구한다. callback이 null이면 생성 시 `IllegalArgumentException`이다. `start()`에서 `addMILStatusListener(context, listener)`를 호출하고 `close()`에서 같은 listener 인스턴스로 해제한다. HMD5의 `HSMILListener` 생성자는 인자 없는 `Handler()`를 만들고, 그 Handler는 생성 스레드의 `Looper`가 없으면 예외를 던진다. 따라서 listener 생성은 메인 Looper에서 동기 실행한다. HMD5에는 등록·해제 메서드 자체가 메인 Looper를 요구한다는 근거가 없어 두 호출은 caller thread에서 실행한다. callback Binder stub은 listener 생성 때 만들어진 Handler에 메시지를 보내므로 callback은 그 Looper에서 처리된다. 이 경계는 Looper가 없는 진단 worker thread에서 listener를 생성하던 문제를 다루며, OEM 서비스의 권한 정책과 HMD5 런타임 접근은 확인하지 않는다. callback 최초 전달 전 각 `getLast...Raw()`는 null이며, 전달된 원값은 별도 callback과 getter로 제공된다. 값은 두 소비 callback을 부르기 전에 모두 저장한다. 한 callback이 `RuntimeException`을 던져도 다른 callback을 호출한 뒤 첫 예외를 다시 던진다. OEM status 자체가 null이면 해당 이벤트를 무시한다. 등록 호출 반환만으로 실제 이벤트 전달을 보장하지 않는다. 등록·해제 호출 예외는 `CALL_FAILED`로 전달하며, 닫힌 observer 재시작은 `CLIENT_CLOSED`다. 이 API는 adapter 획득 경로를 대신하지 않는다.

### HMD5 MIL 정적 근거 (2026-11-26)

현행 입력은 [기준 명세](../../10_specification/current_hmd5_baseline_2026-11-26.md)의 `system.ext4`이며, JA-24가 기록한 SHA-256은 `b67e593dac04b4102a06d0f8eb2a5208724cf1a90243b7b150e55a0ca67dafda`다. 이 이미지의 `/framework/com.hkmc.ext.hcan.odex`에서 `TM_HSCANAdapter.addMILStatusListener(Context, HSMILListener)`와 `removeMILStatusListener(HSMILListener)`를 확인했다. 등록 래퍼는 Context에서 package name을 읽어 Binder `ITM_HSCANService.addMILStatusListener(I_HSMILStatusListener, String)`에 전달한다. callback은 `onNotiMILStatus(HSMILStatus)`이며 `getLowFuelStatus(): byte`와 `getEMSMILStatus(): byte`를 읽는다. 이 경로는 listener 등록·해제와 상태 조회뿐이며, 이 구현은 HSCAN 제어·진단 요청 메서드를 호출하지 않는다. byte 값의 차량 의미는 미확인이다.

HMD5의 `/framework` 라이브러리는 `com.hkmc.ext.hcan`을 제공하도록 등록되어 있고 `/app2/Settings.odex` 및 `/app2/HKMC_Climate.odex`를 확인했지만, 두 앱에서 MIL listener 등록·해제 호출은 찾지 못했다. Settings manifest가 `com.hkmc.permission.AUTOMOTIVE_STATE`를 요청한다는 사실만으로 이 MIL API의 권한 요구를 확정할 수 없다. `ITM_HSCANService`의 서버 구현과 권한 검사는 분석한 Java/Odex 입력에서 확인되지 않았으므로 일반 앱 접근 권한과 실제 등록·callback 성공은 미확인이다.

`read(context): Snapshot`은 위 8개 adapter getter 외의 별도 묶음 API다. 속도와 주행거리를 순차 조회하고 둘 다 성공해야 결과를 반환한다. 독립 getter는 각각 실패를 처리할 수 있다. 속도·거리·연비 조회는 reflection 반환이 `Number`이면 `float`로 변환한다. 나머지 다섯 adapter 원값 getter는 각각 지정된 원시 반환형을 요구한다. `FuelEconomyUnit`이 null이면 `IllegalArgumentException`이다.

JAR consumer fixture는 8개 adapter getter와 `read()`, typed RSS ABS/TCS/ESP helpers 및 두 MIL observer factory를 API 17 classpath로 컴파일한다. RSS·MIL용 최소 compile-only signature는 compile classpath에 제공하지만 public JAR에서 제외되는지도 검사한다. fake RSS 객체는 세 boolean 원값 및 각 getter의 실패 분류를 확인한다. fake MIL adapter는 최초 미수신 null, 두 byte의 경계 원값, 단일 callback 하위 호환, 각 callback 예외 시 상대 callback 실행, null callback·status 정책, 부분 등록 실패 정리, 동일 listener 해제와 실패 후 재시도를 확인한다. 실제 OEM 라이브러리의 callback이나 차량 값은 검사하지 않는다.

## 소비 앱에서 호출

이 프로토타입은 Gradle/AAR 대신 소비 앱이 가져올 수 있는 독립 JAR을 제공한다. 프로젝트 루트에서 출력 파일이 아직 없고 그 상위 폴더가 존재하는 경로를 지정해 만든다:

```sh
sh prototype/hscan-read/build.sh /path/to/app/libs/hscan-read.jar
```

소비 앱은 JAR을 compile/runtime classpath에 넣고, 모듈의 `AndroidManifest.xml` 선언을 병합할 수 있다. 이 manifest는 API 17 대상, `com.hkmc.permission.AUTOMOTIVE_STATE` 요청 및 필수 `com.hkmc.ext.hcan` 라이브러리를 선언한다. HMD5 정적 입력에서는 이 권한이 MIL listener에 필요한지 또는 충분한지 확인되지 않았으며, Settings manifest의 동일 권한 요청만으로 요구사항을 단정하지 않는다. JAR에는 Android SDK 클래스나 OEM stub/library가 포함되지 않는다. `HSRSSSignalStatus`, `HSMILStatus`, `HSMILListener`의 최소 compile-only signature는 JAR을 만들고 consumer fixture를 컴파일하는 데만 사용하며, 최종 JAR에는 넣지 않는다. 실제 소비 앱은 OEM HSCAN 타입을 제공하는 compile classpath와 adapter 인스턴스가 필요하다. 대상 Android 이미지가 실제 OEM 공유 라이브러리를 제공해야 하며, manifest 선언만으로 접근 권한이나 실차 호환성이 보장되지는 않는다. `sh prototype/hscan-read/check.sh`는 이 계약을 API 17로 컴파일하고 fake adapter/status 객체를 검사한다.

RSS helper의 OEM 타입을 컴파일할 때 실제 OEM 라이브러리가 준비되지 않았다면 최소 서명 JAR을 별도로 만들 수 있다.

```sh
sh prototype/hscan-read/build-compile-only.sh /path/to/compile-only/hscan-signatures.jar
```

이 JAR은 `HSRSSSignalStatus`의 `getAbs()Z`·`getTcs()Z`·`getEsp()Z`, `TM_HSCANAdapter`의 MIL 등록·해제, `HSMILListener`, `HSMILStatus`의 필요한 메서드만 선언하는 컴파일용 대역이다. 앱의 compile-only classpath에만 추가하고 APK나 런타임 classpath에 넣지 않는다. 자동으로 앱에 포함되는 `libs` 폴더 대신 별도 경로를 사용한다. 대상 기기의 OEM 공유 라이브러리가 실제 클래스를 제공해야 한다. 검사에서는 생성한 두 JAR로 소비 코드를 컴파일하고 OEM 클래스가 실행용 JAR과 소비 컴파일 출력에 들어가지 않는지 확인한다.

```java
HscanReadClient hscan = new HscanReadClient();
try {
    float speed = hscan.readSpeed(context); // 독립 조회
    // speed 사용 시 단위·최신성은 실차 확인 전까지 미확정이다.
} catch (HscanReadException e) {
    // 이 값만 실패 처리하고 reason/cause를 기록한다.
    HscanReadException.Reason reason = e.getReason();
}
try {
    float distance = hscan.readOdometer(context); // 앞 조회와 독립
    // distance 사용 시 단위·최신성은 실차 확인 전까지 미확정이다.
} catch (HscanReadException e) {
    // 주행거리 실패를 별도로 처리한다.
    HscanReadException.Reason reason = e.getReason();
}
try {
    float economy = hscan.readInstantFuelEconomy(
            context, HscanReadClient.FuelEconomyUnit.KM_PER_LITER);
} catch (HscanReadException e) {
    // getter 호출 실패를 처리한다.
    HscanReadException.Reason reason = e.getReason();
}
```

`getReason()`은 `INVALID_CONTEXT`, `LIBRARY_UNAVAILABLE`, `SERVICE_UNAVAILABLE`, `API_MISMATCH`, `CALL_FAILED`, `CLIENT_CLOSED` 중 하나를 반환하며, 원인 예외가 있으면 `getCause()`로 확인한다.

이미 RSS callback에서 전달받은 객체라면 ABS, TCS 또는 ESP boolean만 추출할 수 있다. 이 호출은 listener를 등록하지 않는다.

```java
boolean absRaw = hscan.readRssAbsRaw(signalStatus);
boolean tcsRaw = hscan.readRssTcsRaw(signalStatus);
boolean espRaw = hscan.readRssEspRaw(signalStatus);
```

순간 연비 조회는 `readInstantFuelEconomy(context, FuelEconomyUnit)`를 사용한다. JS 앱의 직접 getter 호출과 단위 선택 근거는 [주행정보 분석](../../evidence/js_soundhound_hscan_2026-11-22.md) 및 [원문 발췌](../../evidence/js_soundhound_hscan_excerpts_2026-11-22.txt)에 있다. 단위는 `KM_PER_LITER`(0), `US_MPG`(1), `UK_MPG`(2), `LITERS_PER_100_KM`(3)으로 표현했다. 앱의 단위 이름과 getter 호출은 정적 근거이며, 반환값의 실제 단위·유효성·최신성은 차량에서 검증되지 않았다. JS 앱 래퍼는 원격 예외 때 -1을 반환하지만, 이 클라이언트는 invocation 예외를 `CALL_FAILED`로 전달한다. 일반 float 반환값 -1의 의미는 검증되지 않았으므로 오류 sentinel로 단정하지 않는다.

두 값을 각각 try/catch해 한쪽 조회 실패가 다른 값의 결과 사용을 막지 않게 한다. 함께 조회해야 한다면 `read(context)`가 `Snapshot`의 `speedKmh`, `odometerKm`, `sampledAtMillis`를 반환하지만, getter는 순차 호출이며 원자적 표본이 아니다. `sampledAtMillis`는 호출 완료 시점의 호스트 시각이지 차량 신호 수신 시각이나 최신성 지표가 아니다. 0도 정차 또는 유효한 거리로 단정하지 않는다.

모듈 경계도 분리한다. `HscanReadClient`는 OEM adapter getter를 동기 호출해 스칼라 값을 반환한다. `prototype/hscan-mux-read`의 `HscanMuxReader`는 별도 API로 로컬 소켓의 raw byte stream만 읽고, `prototype/hscan-diagnostic-broadcast`의 reader는 별도 진단 완료 broadcast를 관찰한다. 이들은 하나의 통합 API나 서로 대체 가능한 데이터 출처가 아니다.

## 추가 getter 근거 보류

2026-11-23에 기존 JS V119 스냅샷의 식별된 `/app/HKMC_TAppService.odex`를 확인했다. 프로젝트의 [원본 해시 목록](../../evidence/snapshot_odex_hashes_2026-11-21.tsv)에는 SHA-256 `724a34efe8923dbd6edc0e9fa187ee441427574eb6af043375c7267b5d231cb8`이 기록되어 있다. 현재 프로젝트 내부에는 이 ODEX 원본 파일이 없으며, 같은 해시의 이전 작업 사본은 `/private/tmp/js-api-apk-evidence-20261121/HKMC_TAppService.odex`에 있다. 임시 raw smali `HSCanApis.smali`의 SHA-256은 기존 기록과 일치하는 `acf20a746d2b808bbade1a2464c0dd9ea9a5d584b851354b0313b1d0cd7185bf`이고 그 안에는 앱의 `TM_HSCANAdapter.getActiveMILOnStatus()I` 인자 없는 직접 호출이 있다. 이번에는 원본에서 추출을 재실행해 raw smali의 생성 과정을 검증하지 않았다.

2026-11-23 당시에는 원본 ODEX와 raw 추출물이 프로젝트 밖의 임시 파일이어서 재현 가능한 추출을 확인하지 못했고, 그 이유로 이 getter를 API에 추가하지 않았다. 이 보류는 과거 작업 범위의 판단이다. 현재 HMD5 이미지에서는 해당 호출·권한·입력이 확인되지 않았으며, 과거 특정 앱 버전의 자산 확보를 현행 조사나 공통 점검의 선행조건으로 삼지 않는다. 임시 파일의 존재는 지속성을 보장하지 않는다.

2026-11-23 재확인: 프로젝트 내부를 `HKMC_TAppService.odex` 파일명으로 숨김·무시 파일을 포함해 검색하고 별도 `find`로도 확인했으나 일치 파일이 없었다. 따라서 당시에는 프로젝트 내 원본의 해시 계산과 getter 추출을 수행하지 못했고 API 구현도 보류했다. 예상 SHA-256 `724a34efe8923dbd6edc0e9fa187ee441427574eb6af043375c7267b5d231cb8`과 JS V119 `/app/HKMC_TAppService.odex` 경로는 과거 조사 출처로 보존한다. [원본 목록](../../evidence/snapshot_odex_hashes_2026-11-21.tsv)의 해시는 파일 자체를 이번에 검증한 결과가 아니며, 현재 HMD5 호출·권한·입력 계약을 입증하지 않는다.

## 연료 경고 관련 원값

`readLowFuelWarnRaw(context)`는 JS V119 텔레매틱스 앱의 `HSCanApis.getLowFuelWarn()B`가 인자 없이 직접 호출하는 OEM `TM_HSCANAdapter.getLowFuelWarn()B`의 `byte` 값을 그대로 반환한다. 앱 raw smali 2122–2139행에서 호출과 반환을 확인했다. 추출물 SHA-256은 `acf20a746d2b808bbade1a2464c0dd9ea9a5d584b851354b0313b1d0cd7185bf`이며 원본 ODEX 해시는 [기존 근거](../../evidence/hscan_fuel_display_2026-11-22.md)에 기록되어 있다. 호출 실패는 `HscanReadException`으로 전달한다.

메서드명 이외에 각 코드와 실제 경고 상태의 대응, 오류 표시·최신성, 일반 앱 접근 및 실차 값은 미확인이다. 별도 MIL listener의 값과 동일하다고 단정하지 않는다. 호스트 fake 검사는 부호 있는 `byte` 원값 보존과 호출 실패를 확인한다.

## 엔진 가동 시간 관련 원값

`readEngineRunningTimeRaw(context)`는 JS V119 텔레매틱스 앱의 `HSCanApis.getEngineRunningTime()J`가 인자 없이 직접 호출하는 OEM `TM_HSCANAdapter.getEngineRunningTime()J`의 `long`을 변환 없이 반환한다. 앱 raw smali 1745–1762행에서 호출과 반환을 확인했으며 추출물 SHA-256은 `acf20a746d2b808bbade1a2464c0dd9ea9a5d584b851354b0313b1d0cd7185bf`다. 원본 ODEX 해시는 [기존 근거](../../evidence/hscan_fuel_display_2026-11-22.md)에 기록되어 있다. 호출 실패는 `HscanReadException`으로 전달한다.

메서드명 외에 숫자의 단위·측정 범위·초기화 조건·오류 표시·최신성은 확인되지 않았다. 일반 앱 접근과 실차 값도 미검증이다. 호스트 fake 검사에서는 32비트를 넘는 값과 `long`의 양 끝값을 보존한다.

## 기어 위치 원값

`readGearPositionRaw(context)`는 JS V119 텔레매틱스 앱의 `HSCanApis.getGearPosition()I`가 직접 호출하는 OEM `TM_HSCANAdapter.getGearPosition()I`의 정수 결과를 그대로 반환한다. 앱 raw smali 1998–2015행에서 인자 없는 호출과 반환을 확인했다. 해당 추출물 SHA-256은 `acf20a746d2b808bbade1a2464c0dd9ea9a5d584b851354b0313b1d0cd7185bf`이며 원본 ODEX 해시는 [기존 근거](../../evidence/hscan_fuel_display_2026-11-22.md)에 기록되어 있다. OEM 호출 실패는 `HscanReadException`으로 전달한다.

반환 숫자와 실제 P·R·N·D 등의 대응, 오류·미수신 표시, 값의 최신성 및 일반 앱 접근 가능성은 미확인이다. 코드값을 기어 상태나 안전 조건으로 해석하지 않는다. 비교 이미지의 [별도 조사](../../evidence/hscan_gear_access_2026-11-21.txt)는 보존된 별도 출처의 분석이며 현재 HMD5 입력의 동작 증거가 아니다.

## 주행 가능 거리 관련 원값

`readDistanceEmptyRaw(context)`는 JS V119 텔레매틱스 앱의 `HSCanApis.getDistanceEmptyInfo()I`가 인자 없이 직접 호출하는 OEM `TM_HSCANAdapter.getDistanceEmptyInfo()I`의 정수 결과를 변환 없이 반환한다. 앱의 raw smali 1639–1654행에서 getter 호출과 반환을 확인했다. 해당 추출물 SHA-256은 `acf20a746d2b808bbade1a2464c0dd9ea9a5d584b851354b0313b1d0cd7185bf`이며 원본 ODEX 해시는 [기존 근거](../../evidence/hscan_fuel_display_2026-11-22.md)에 기록되어 있다. 호출 시 예외는 `HscanReadException`으로 전달한다.

메서드명은 주행 가능 거리를 시사하지만, 실제 단위·값 범위·오류 또는 미수신 표시·최신성과 일반 앱 접근은 확인되지 않았다. 음수나 0을 포함한 숫자를 이 API에서 유효한 거리 또는 오류로 해석하지 않는다. 정적 JS 앱 코드와 호스트 fake 검사는 차량 동작의 증거가 아니다.

## 연료 표시 코드와 MIL observer 경계

`readFuelDisplayLevelRaw(context)`는 JS 앱의 `HSCanApis.getFuel()I`가 호출하는 OEM `getFuelDispLvl()I`의 정수 반환값을 변환 없이 전달한다. JS 앱 wrapper는 `RemoteException` 시 13을 반환하지만 이 모듈은 호출 실패를 `CALL_FAILED`로 구분한다. 정상 반환된 13을 포함해 어떤 숫자도 리터·퍼센트·유효한 실제 표시 단계나 오류로 단정하지 않는다. 비교 시스템의 변환과 JS 근거는 [연료 표시 조사](../../evidence/hscan_fuel_display_2026-11-22.md)에 구분되어 있다. 일반 앱의 접근, 수신·값 의미와 최신성은 미검증이다.

JS 음악 앱의 저장 발췌에는 OEM MIL listener 등록·해제 호출과 `getLowFuelStatus()B`, `getEMSMILStatus()B` 소비가 있다. 동일 ODEX 해시의 raw 추출물에서 callback 선언 `onNotiMILStatus(HSMILStatus)V`도 재확인했다. 이를 바탕으로 명시적 시작·해제, 각 상태의 미수신 null 및 byte 원값 callback/getter를 제공한다. 생산자 구현, 등록 성공, 값 코드의 차량 의미와 신선도, 일반 앱 접근 및 실차 전달은 미확인이다. [JS 앱 근거](../../evidence/js_soundhound_hscan_2026-11-22.md), [저장 발췌](../../evidence/js_soundhound_hscan_excerpts_2026-11-22.txt).

## 호스트에서 확인

프로젝트 루트에서 다음 명령으로 API 17 플랫폼을 기준으로 Java 7 바이트코드 컴파일을 확인한다.

```sh
sh prototype/hscan-read/check.sh
```

이 검사는 Android 4.2.2 SDK API 17 컴파일로 JAR을 만들고, 그 JAR을 classpath에 둔 소비 코드 컴파일과 가짜 어댑터 기반 속도·주행거리·순간 연비 조회, 네 연비 단위 전달, 연료 표시·주행 가능 거리·기어 위치 정수, 엔진 가동 시간 long, 연료 경고 byte 원값, RSS callback status의 `getAbs()Z`·`getTcs()Z`·`getEsp()Z` boolean 원값, 호출 실패와 오류 분류를 확인한다. compile-only OEM status signature가 JAR에서 제외되는지도 확인한다. APK 패키징·설치, JS 실차에서의 OEM 공유 라이브러리 로딩, 서비스 검색, 실제 차량 값과 이벤트 전달은 확인하지 않는다.
