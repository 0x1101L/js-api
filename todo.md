# 현재 작업

## 2026-12-08 차량 데이터 플러그인

- [공통 계약](10_specification/vehicle_plugin.md)과 [전환 계획](11_plan/plan_2026-12-08_public_plugin.md)을 기준으로 진행한다. 차량 enum 선택, 제한 모드, 공통 상태 API, 신호 유효성·만료·HSCAN 우선, 원시 최신값 스냅샷과 테스터의 JSON 저장을 구현했다.
- Dashboard `78edc0b`의 차량별 HSCAN 및 텔레메트리 로직을 이식했다. Android 브리지는 읽기 전용 HSCAN, BCM 점화, MICOM 속도, N모드, 표시 제한 후보에 연결한다. `NORMAL`은 기기 정보와 선택 프로필의 기본 일치를 가리킨다. 현행 HMD5 권한과 실제 값 수신은 미확인이다.
- [앱 연동](20_documents/vehicle_plugin_integration.md), [API 레퍼런스](20_documents/vehicle_plugin_reference.md), [테스터 디버깅](20_documents/vehicle_plugin_debugging.md) 문서를 README에 연결했다. 앞으로의 갱신 기준은 [작업 규칙](AGENTS.md#6-앱-개발자-문서)에 둔다.
- `python3 scripts/checks.py host --output build/results/vehicle-plugin-host-main-05.json`에서 12개 검사 그룹 통과, 실패 0건. API 17 Java 7 소비자 컴파일, 합성 디코더 재생, 세션/Fake, 시험용 APK 패키징과 서명 검사까지 확인했다. 기기 설치와 런타임·실차 검증은 남아 있다.

### 다음 작업

1. 현행 HMD5의 OEM 계약과 접근 권한을 확인하고 사용자용 시험 인계를 준비한다. 기준 커밋, 서명된 APK 식별 정보, 항목별 시험 절차가 준비되면 사용자가 비root ADB로 설치·실행한다. Android 런타임의 연결·권한과 실차 신호 수신·값 의미를 각각 기록한다.
2. PGS 상태 관찰과 DCT 온도 읽기 요청을 연결한다. 현행 HMD5 계약을 대조하고, DCT 요청은 설정을 켜고 허용 조건을 모두 충족한 경우에만 실행하도록 검증한다.
3. Dashboard 어댑터에서 차량 enum·설정·상태를 연결한다. 동일 입력에서 기존 경로와 값·단위·만료를 대조하고 전환을 확인한다.
4. 같은 플러그인에 AVRCP와 위젯 미디어 수신을 연결하고, 확인한 동작과 권한 제약을 연동 문서에 반영한다.

저장소 공개와 첫 배포는 별도 범위다.

## 2026-11-26 현행 HMD5 기준 감사 (JA-24)

단일 정적 입력은 `/Users/horyeong/projects/car/hmd5gen/avd/research/avd_lab/oem-system/system.ext4` (SHA-256 `b67e593dac04b4102a06d0f8eb2a5208724cf1a90243b7b150e55a0ca67dafda`)이다. SHA-256을 파일에서 다시 계산해 HMD5 프로젝트와 JA-23에 기록된 값을 확인했다. 다른 run 복사본·과거 앱 snapshot·비교 이미지의 자료는 현행 HMD5 ABI나 요구조건의 근거로 사용하지 않는다.

아래의 V119/V141로 시작하는 기존 항목은 해당 시점에 보존한 자료·코드·검사 결과의 출처 이력이다. 현행 HMD5 지원 계약이나 실행 선행조건으로 취급하지 않는다. HMD5 이미지에서 호출·권한·입력이 확인되지 않은 기능은 미확인으로 두며, 라벨을 이유로 구현 경로를 나누거나 검사를 생략하지 않는다. 현재 직접 확인된 정적 호출 범위와 잔여 미확인은 [현행 기준 명세](10_specification/current_hmd5_baseline_2026-11-26.md)에 기록한다.

JA-24 통합 대조 완료: JA-14/16은 과거 실행 결과와 현행 HMD5 미확인을 분리해 두었고, 사용자 자료가 필요한 상태를 In Progress로 유지한다. JA-20~23 및 JA-10/12의 완료 범위도 Paca 상태·현행 입력과 대조했다. API 17 호스트 검사에서 core 58건, ProviderReader 58건, ProviderObserver 15건, 통합 API 926건, Bluetooth widget 6건, 진단 sanitizer 12개 그룹을 통과했고 HSCAN/MICOM lifecycle, HSCAN mux, broadcast, N-mode decoder, TAppService lifecycle의 호스트 대역 검사도 통과했다. MICOM 검사는 `ANDROID_BUILD_TOOLS=/nonexistent`로 실행해 임시 APK 패키징만 건너뛰었다. 새 APK 생성·ADB·설치·실차·송신·권한 우회·AVD 실행 및 port-to-flo 변경은 하지 않았다. 상세 감사와 미확인 경계는 Paca `Overview/JA-24 현행 HMD5 기준 감사` 및 이 문서의 현행 기준 명세를 따른다.

## 2026-11-26 JA-16 HSCAN MIL Looper 호스트 후속

Tester `MainActivity.runScan()`이 `vehicleApi.start()`를 Looper 없는 worker thread에서 부르는 코드를 확인했다. HMD5 HSCAN ODEX에서 `HSMILListener`가 no-arg `Handler()`를 만들고 Binder callback을 그 Handler에 전달하는 것을 확인했다. API 17 framework의 Handler는 생성 스레드에 Looper가 없으면 예외를 던진다. 이에 listener 생성만 main Looper로 전달하며, HMD5가 main Looper 호출을 요구한다고 확인되지 않은 adapter 등록·해제는 caller thread에서 실행한다. `HscanVehicleDataSource`는 start/close 경합 중 source monitor를 놓는다. 이는 listener 생성의 Looper 실패를 다루는 구현이다. OEM 서비스 권한과 HMD5 런타임 접근은 미확인이다.

첫 API 17 host suite 실행은 12개 중 `micom-read`만 실패했다. MICOM 호스트 검사에서 재사용하는 HSCAN fake 클래스가 새 `android.os.Looper`/`Handler` 대역을 참조하지만 컴파일 목록에는 해당 파일이 없었다. `prototype/micom-read/check.sh`에 HSCAN Looper 대역을 추가한 뒤 `python3 scripts/checks.py host --output build/results/vehicle-api-host-20261126-ja16-hscan-looper-r2.json`를 재실행해 12 checks, 0 failed를 확인했다. 통합 API 검사는 926 assertions, Tester first-test 검사는 5건, diagnostic sanitizer는 12건을 통과했고 API 17 compile/package/signature checks도 통과했다.

호스트 package checks가 `build/tmp/` 아래에 만든 임시 APK는 검사 종료 시 정리됐다. `handoff/` APK를 생성하지 않았고 ADB·설치·Android runtime·실차 검증도 하지 않았다. JA-16은 Paca에서 In Progress다. JA-18/JA-19 임시 실차 시험 APK의 재빌드와 실행 절차는 별도 승인이 있기 전까지 보류한다.

Worker는 `HscanVehicleDataSourceHostTest`에서 start/close 경합을 확인한다. fake main Looper가 HMD5 기본 Handler의 Looper 요구를 모사해 listener 생성이 준비된 Looper에서 실행되는지 확인하고, adapter 등록·해제가 caller thread에서 실행되는지와 종료 후 source 상태가 `CLOSED`인지 확인한다. HMD5 등록·해제의 main Looper 요구는 확인되지 않았다. r3 결과는 당시 구현의 API 17 컴파일·패키징·manifest·서명 검사를 포함해 보존한다. r4 `python3 scripts/checks.py host --output build/results/vehicle-api-host-20261126-ja16-hscan-looper-worker-r4.json` 실행은 12개 검사 그룹 실패 0건이었다. 코어 58, ProviderReader 58, ProviderObserver 15, 통합 API 935 assertions, first-test 5건, diagnostic sanitizer 12건과 API 17 컴파일·패키징·manifest·서명 검사가 통과했고 `git diff --check`도 통과했다. 검사 임시 APK는 정리됐으며 handoff APK는 만들지 않았다. ADB·설치·Android runtime·실차 검증은 하지 않았다.

2026년 11월 23일 목표 재설정 기준. 과거에는 후속 조사 234회와 API 17 모듈 8개가 기록되었으나, 이는 새 목표의 완료율이 아니다. 전체 펌웨어 경로 조사 대신 사용자에게 필요한 기능 API와 사용자가 검증할 수 있는 테스트 흐름을 완성한다. 이번 목표 조정은 조사 회차가 아니다.

## 목표와 범위

벨로스터 JS의 필요한 기능을 Android 4.2.2 / API 17 API로 제공한다. 선택 기능에 직접 필요한 경로만 조사하고 구현·호스트 검사를 진행한다. 실차 테스트는 별도 단계로 사용자가 ADB로 수행하며 에이전트는 ADB 실행 파일/서버로 장치 확인·명령·검증을 하지 않는다. 사용자가 테스트 준비를 명시적으로 요청한 경우에만 사용자 실행 도구를 준비한다. 상세 규칙은 [AGENTS.md](AGENTS.md), [목표](10_specification/project_goal.md)를 따른다.

## 현재까지

- 확보한 스냅샷 APK 84개 선언과 선정 ODEX 71개의 특정 차량 API 타입을 목록화했다. 이는 전체 앱 코드 분석 완료가 아니다.
- HSCAN·MICOM, 차체·공조·N 모드, 차량 설정·진단 저장소, 블루투스·미디어 및 후킹 후보를 정적 조사하고 기능별 근거를 정리했다. JS 자료와 비교 시스템의 근거는 구분한다. [현황판](20_documents/project_status_dashboard.md), [보고서](20_documents/api_access_report_2026-11-21.md)
- 기록상 작성된 API 17 모듈 8개가 컴파일 검사를 통과했다. 일부 호스트 대역 검사는 실제 장치 동작을 뜻하지 않는다.
- 과거 231~233회는 비교 시스템 리스너의 등록·전달·해제, 234회는 JS 앱 주차 브레이크 조회 슬롯의 비교 프레임워크를 이용한 조건부 복원이다. 그 기록에서 자료 간 빌드 연결과 실차 적용은 확인되지 않았다. 이는 과거 근거의 범위이며 현재 HMD5 작업의 선행조건이 아니다. [회차별 기록](20_documents/investigation_log.md)
- 마지막 기록의 ADB 장치 목록은 연결 장치 0대였다. 그 이후 연결 상태 및 실차 API 동작은 확인하지 않았다. [장치 확인](evidence/vehicle_readonly_check_2026-11-22.md)

## 2026-11-25 JA-5 통합 Vehicle API Tester

8개 프로토타입을 `RealVehicleAdapter`의 도메인 source로 등록하고 통합 `VehicleApi` 진단 앱을 추가했다. HSCAN/MICOM은 getter와 callback을 분리해 결과화하며, Provider 조회 결과는 행 값을 버리고 상태·개수만 전달한다. Binder·socket 경로는 앱 시작 후 비동기로 제한 수집하고, HSCAN raw payload·Binder 문자열은 덤프하지 않는다. broadcast는 발신자 미인증으로, N모드는 현재 OEM event producer가 없어 `NO_EVENT_PRODUCER`로 표시한다. Paca `Overview/JA-5 통합 구현 및 실차 점검 절차` 문서에 통합 경로와 사용·검증 경계를 기록했다.

2026-11-25 API 17/Java 7 빌드, DEX·manifest 검사(8 domain source 포함, OEM compile-only class 정의 0), APK v1/v2/v3 서명 확인을 통과했다. `python3 scripts/checks.py host --output build/results/vehicle-api-host-20261125-ja5-final.json`은 10 checks, 0 failed다. APK는 `build/artifacts/js-api-vehicle-tester-20261125-final.apk` (SHA-256 `0a1fcf0cda71aafa651c17423b3e908e8b4d66d479e07bca61e4eca4b8c2468a`)다. 설치·Android 런타임·일반 UID 접근·차량 값은 아직 확인하지 않았다.

## API·점검 앱 설계

기존 수집 흐름을 [로직 문서](12_logic/current_data_paths_2026-11-22.md)로 정리하고 [API·점검 앱 기획](11_plan/plan_2026-11-22_api_tester.md) 및 [구성 보고서](20_documents/api_tester_design_report_2026-11-22.md)를 작성했다. 통합 API core와 점검 APK는 구현·호스트 검사·서명 검증을 마쳤다. 설치·Android 런타임·실차 접근 검증은 아직 하지 않았다.

Dashboard의 신호 활용·변환·검증 경험을 [참고 장부](12_logic/dashboard_value_reference_2026-11-22.md)에서 지속 추적하며, 새 근거와 API 적용·미확인을 함께 갱신한다.

## 2026-11-23 첫 기능과 검사 준비

속도·주행거리 독립 조회를 우선 구현하고 기존 8개 호스트 검사를 순차 실행기로 묶었다. API 17 컴파일·가짜 어댑터 검사와 8개 기존 검사가 통과했다. API 17로 컴파일한 `HscanReadClient`/`HscanReadException`만 담는 재사용 JAR 빌드와 JAR 소비 컴파일 검사를 기존 HSCAN 체크에 연결했다. HSCAN 독립 조회 공개 API의 소비 오류 경계도 보완했다. JS 앱에서 직접 사용하는 순간 연비 `getCurrentFuelEconomy(byte): float`를 확인해 `FuelEconomyUnit`과 `readInstantFuelEconomy`를 HSCAN getter JAR에 추가했다. 속도·거리·순간 연비는 동일 HSCAN getter client 안의 별도 메서드이고, `HscanMuxReader` raw stream 및 진단 broadcast observer와는 별개 모듈/API다. API 17 JAR consumer compile과 fake adapter의 네 단위 전달·실패 분류 검사가 통과했다. 실차 단위/값 검증은 미수행이다. OEM 라이브러리/의존성 누락은 `LIBRARY_UNAVAILABLE`, 메서드/반환 형식 불일치는 `API_MISMATCH`로 전달하며, 숫자가 아닌/null 반환을 호스트 검사한다. API 17 컴파일과 통합 호스트 검사 8개가 통과했다. 이 증거는 앱 런타임이나 실차 동작을 뜻하지 않는다. [HSCAN 읽기 API](prototype/hscan-read/README.md). 별도 시험 APK는 로컬 빌드·서명 검사를 마쳤으며 설치 및 실차 실행은 하지 않았다. 이전 세션에서 ADB 장치 목록 확인 명령을 실행했으나 장치가 없었고, 차량 데이터 조회는 하지 않았다. 새 규칙에 따라 이후 에이전트는 ADB 명령을 실행하지 않는다. [검사 목록·사용자 실행 안내](20_documents/hscan_first_test_2026-11-23.md)

HSCAN 전체 데이터 수신은 별도 미완료다. 과거 JS 앱 자료에서 확인된 범위는 속도·거리·순간 연비 getter와 해당 앱이 전달하는 선택 단위까지이며 raw socket framing, field encoding, socket offset에 대응하는 신호 목록은 미확인이다. 보존된 비교 이미지 parser의 record framing/checksum과 차종별 변환은 해당 이미지의 출처 근거일 뿐 HMD5의 socket 규격이 아니다. 따라서 `HscanMuxReader`는 raw stream 청크만 제공하며 decoder·signal model은 구현하지 않았다. 후속 판단은 HMD5 입력에서 raw-to-parser 경로와 message/profile·field mapping을 직접 확인하거나, 펌웨어 식별 및 기대값 출처가 분리된 사용자 capture로 별도 대조해야 한다. [근거와 경계](prototype/hscan-mux-read/README.md). 시험 앱의 256바이트 단일 수신은 이 API와 별도이며, 실차 소켓 접근은 미검증이다. 2026-11-23 재실행에서 HSCAN mux API 17/fake socket 검사와 HSCAN JAR 소비 API 17/fake adapter 검사가 모두 통과했다. 이는 과거 비교 코드나 실차 동작을 증명하지 않는다.

## 2026-11-23 MIL 경로와 연료 표시 getter

당시 보존된 음악 앱 자료에서는 MIL 경로가 OEM listener 등록·해제와 상태 객체 조회였으며 broadcast 발신은 확인되지 않았다. 그 자료만으로 callback 전체 선언과 producer·등록 조건은 완전히 정리되지 않았다. 이후 raw 상태 helper는 추가됐지만 현재 HMD5의 호출·권한·입력 계약과 runtime 전달은 미확인이다. 후속 검증은 HMD5 입력의 직접 근거와 출처가 분리된 runtime 표본을 각각 대조한다. [판정](prototype/hscan-read/README.md#연료-표시-코드와-mil-listener-경계)

대체 getter는 JS 앱 raw smali에서 `getFuelDispLvl()I` 호출을 확인해 반환 정수를 변환 없이 전달하는 `readFuelDisplayLevelRaw`로 추가했다. 앱 wrapper의 원격 예외 기본값 13은 이 클라이언트의 호출 실패와 구분한다. 숫자의 실제 의미·신선도 및 일반 앱 접근은 미확인이다. [근거](evidence/hscan_fuel_display_2026-11-22.md)

## 2026-11-23 주행 가능 거리 관련 원값 조회

JS V119 텔레매틱스 앱의 직접 호출 `getDistanceEmptyInfo()I`를 근거로 `HscanReadClient.readDistanceEmptyRaw(context)`를 추가했다. 정수 원값을 보존하며 호출 실패를 예외로 구분한다. 실제 단위·의미·최신성 및 일반 앱 접근은 미검증이다. 기존 API 17 JAR 소비 fixture와 fake adapter를 확장했고, `scripts/checks.py host` 통합 검사 8개가 모두 통과했다. 실행 경로의 ADB 비호출을 먼저 확인했으며 차량 접근은 하지 않았다. [호출 근거와 경계](prototype/hscan-read/README.md#주행-가능-거리-관련-원값)

## 2026-11-23 기어 위치 원값 조회

JS V119 텔레매틱스 앱의 OEM 직접 호출 `getGearPosition()I`를 근거로 `readGearPositionRaw(context)`를 추가했다. 정수 원값과 호출 실패를 구분하며, 기어 코드의 의미·최신성과 일반 앱 접근은 미확인이다. 기존 API 17 JAR 소비 fixture와 fake adapter를 확장하고 기존 통합 host 검사 8개를 통과했다. 검사의 ADB 비호출 경로를 확인했으며 차량 접근은 하지 않았다. [호출 근거와 경계](prototype/hscan-read/README.md#기어-위치-원값)

## 2026-11-23 엔진 가동 시간 관련 원값 조회

JS V119 텔레매틱스 앱의 직접 호출 `getEngineRunningTime()J`를 근거로 `readEngineRunningTimeRaw(context)`를 추가했다. `long` 원값을 보존하며 호출 실패를 예외로 구분한다. 단위·범위·초기화 조건·일반 앱 접근과 실차 값은 미확인이다. 기존 API 17 JAR 소비 fixture·fake adapter와 통합 host 검사 8개가 통과했다. ADB 비호출 경로를 확인했으며 차량 접근은 하지 않았다. [호출 근거와 경계](prototype/hscan-read/README.md#엔진-가동-시간-관련-원값)

## 2026-11-23 연료 경고 관련 원값 조회

JS V119 텔레매틱스 앱의 OEM 직접 호출 `getLowFuelWarn()B`를 근거로 `readLowFuelWarnRaw(context)`를 추가했다. `byte` 원값을 보존하고 호출 실패를 구분한다. 값과 경고 상태의 대응·최신성, 일반 앱 접근 및 실차 값은 미검증이다. 기존 API 17 JAR 소비 fixture·fake adapter와 통합 host 검사 8개가 통과했다. ADB 비호출 경로를 확인했으며 차량 접근은 하지 않았다. [호출 근거와 경계](prototype/hscan-read/README.md#연료-경고-관련-원값)

## 2026-11-23 추가 getter 근거 확인 보류

당시 제한 검색에서는 기존 getter 외에 OEM 이름·인자·반환 descriptor가 함께 확인되는 보존 발췌를 찾지 못했다. 임시 JS 앱 추출물은 보존 근거로 승격하지 않았고, `getVehicleStartStatus`는 비교 구현에서 내부 캐시 갱신이 기록되어 읽기 전용 후보로 취급하지 않았다. 추가 API와 검사는 만들지 않았다. 이 기록은 당시 검색 결과다. 이후 API 판단은 HMD5 입력의 호출·권한·입력 근거를 직접 확인하며, 과거 출처 라벨이나 자산 확보 여부를 공통 작업의 선행조건으로 삼지 않는다.

## 2026-11-23 JS 앱 원본 재확인 결과

당시 원본 목록은 JS V119 `/app/HKMC_TAppService.odex` SHA-256 `724a34efe8923dbd6edc0e9fa187ee441427574eb6af043375c7267b5d231cb8`을 기록했다. 과거 조사 사본 경로(`/private/tmp/js-api-apk-evidence-20261121/HKMC_TAppService.odex`), raw smali 해시, `getActiveMILOnStatus()I` 호출 발췌는 출처 이력으로 보존한다. 추출을 재실행하지 않았고 프로젝트 내 해당 원본을 확인하지 못해 그때는 추가 구현을 보류했다. 이 과거 보존 조건은 현행 기준이 아니다. 현재 HMD5에서 관련 호출·권한·입력은 별도 근거가 없어 미확인이다. [당시 근거와 판정](prototype/hscan-read/README.md#추가-getter-근거-보류)

## 2026-11-23 지정 ODEX 프로젝트 내부 재검색

당시 프로젝트 안에서 `HKMC_TAppService.odex`를 찾지 못했고, 원본 목록의 예상 SHA-256과 getter 추출·API 구현·호스트 검사를 검증할 프로젝트 내 원본도 없었다. 당시 다음 입력으로 기록한 ODEX 경로와 해시는 출처 이력으로 보존한다. 현행 HMD5에서 같은 기능의 호출·권한·입력은 미확인으로 남는다. [당시 상세](prototype/hscan-read/README.md#추가-getter-근거-보류)

## 2026-11-23 HSCAN 소비 계약 정리

저장소에 보존된 텔레매틱스 `HSCanApis` [주차 브레이크 발췌](evidence/js_parking_brake_app_2026-11-22.md) 한 범위를 당시 점검했다. 어댑터 생성 호출은 있으나 기존 API에 없는 scalar getter의 직접 호출 descriptor는 그 발췌에서 확인하지 못했다. 추가 추출 없이 구현을 보류한 당시 결과이며, HMD5 기준 호출·권한·입력은 현행 기준 명세에 따라 미확인이다.

`HscanReadClient`의 독립 getter 8개와 별도 묶음 `read()`를 확인해 [소비 계약 표](prototype/hscan-read/README.md#현재-소비-계약과-근거-수준)에 각 반환형·JS 앱 근거·실차 미검증 사항과 기존 JAR/fake 검사 범위를 정리했다. 후속 호스트 검증에서는 adapter 클래스와 별도 getter는 로드되지만 요청한 `getGearPosition` 메서드가 없는 경우를 구성했다. `readGearPositionRaw`는 원인 `NoSuchMethodException`을 보존하고 `API_MISMATCH`로 실패했으며, 기존 통합 host 검사 8개가 모두 통과했다. `sh prototype/hscan-read/check.sh`의 API 17 JAR 소비 컴파일과 fake adapter 검사도 통과했다. 이 테스트들은 호스트의 가짜 adapter에 한정되며 OEM 런타임·차량 동작이나 값 의미는 검증하지 않았다. ADB와 차량 접근은 하지 않았다.

## 2026-11-23 RSS ABS boolean getter

저장소의 [JS RSS 발췌](evidence/js_rss_signal_excerpts_2026-11-22.md) 13행은 `onChangedRSS(HSRSSSignalStatus)` callback 타입을, 23행은 `HSRSSSignalStatus.getAbs()Z` 호출을 보존한다. 이를 근거로 `readRssAbsRaw(HSRSSSignalStatus): boolean`을 기존 JAR에 추가했다. 전달받은 status 객체의 boolean을 그대로 반환하며 listener 등록·polling, 값 의미 해석과 차량 값 검증은 포함하지 않는다. public method 타입을 API 17에서 컴파일하기 위한 최소 `HSRSSSignalStatus.getAbs()Z` compile-only signature를 두고 public JAR에는 포함하지 않도록 검사한다. 기존 consumer fixture와 fake status로 typed 호출, true/false 보존 및 invocation 실패를 확인했다. `sh prototype/hscan-read/check.sh`와 통합 host suite가 통과했고, suite는 8 checks, 0 failed다. 실행 전 host 분기의 ADB 비호출을 확인했다. ADB·서버·기기·차량 접근, 설치와 로그 수집은 하지 않았다. 이 작업 단위는 완료되어 idle이며 전체 js-api 목표는 active로 유지한다. 목표 이탈률은 0%다.

## 다음 작업

### 2026-11-23 HSCAN RSS ESP 원값 helper

- JS V119 `HSCanApis$1.onChangedRSS(HSRSSSignalStatus)V`가 `getEsp()Z`를 호출해 boolean 값을 보존된 내부 setter에 전달한다. 이를 기준으로 callback status의 ESP raw boolean helper 하나를 추가했다. callback 등록, polling, 신호 해석은 포함하지 않는다.
- API 17 consumer compile과 fake status의 true/false 원값, null 및 getter 실패를 검사했다. `sh prototype/hscan-read/check.sh`와 통합 host 결과 `/tmp/js-api-host-rss-esp-20261123-01.json` 모두 통과했으며 suite는 8 checks, 0 failed다. 실행 전 host 경로와 하위 검사에서 ADB 비호출을 확인했다.
- 실제 boolean 의미·신선도, OEM 이벤트 전달, 일반 앱 접근 및 실차 값은 미확인이다. 이 단위는 완료됐고 추정 목표 이탈률은 0%다.

### 2026-11-23 HSCAN RSS TCS 원값 helper

- JS V119 `HSCanApis$1.onChangedRSS(HSRSSSignalStatus)V` 발췌에서 `getTcs()Z` 직접 호출과 boolean 값을 내부 상태 setter로 전달하는 흐름을 확인했다. 기존 `readRssAbsRaw`와 같은 입력 타입의 callback status 원값 추출 helper를 추가했다. 별도 listener 등록이나 신호 의미 해석은 범위에 넣지 않았다.
- fake status의 true/false 원값과 getter 실패 분류, API 17 consumer fixture 호출을 확인했다. `sh prototype/hscan-read/check.sh`와 `python3 scripts/checks.py host --output /tmp/js-api-host-rss-tcs-20261123-01.json`가 통과했고 전체 suite는 8 checks, 0 failed다. 실행 전 host 분기와 하위 check/build 경로에 ADB 호출이 없음을 재확인했다.
- callback 전달, boolean의 차량 의미·신선도, 일반 앱 접근 및 실차 값은 미확인이다. 이 단위는 완료됐고 추정 목표 이탈률은 0%다.

### 2026-11-23 JS HSCAN MIL 연료 부족 상태 관찰

- JS 음악 앱의 보존된 직접 소비 근거에서 `addMILStatusListener(Context,HSMILListener)`, 같은 listener를 넘기는 `removeMILStatusListener(HSMILListener)`, `onNotiMILStatus(HSMILStatus)V`, `getLowFuelStatus()B`를 확인했다. 같은 ODEX 해시의 raw callback 추출물을 재확인해 선언 descriptor를 보존했다.
- 같은 callback의 `getEMSMILStatus()B` 직접 소비도 확인해 두 raw byte를 각각 조회·전달하도록 `observeMilStatusesRaw(...)`를 추가했다. 기존 `observeLowFuelStatusRaw(...)` 단일 getter API는 engine getter를 호출하지 않아 호환성을 유지한다. dual callback은 두 callback 모두 필수이며, 한 callback의 RuntimeException 이후에도 다른 callback을 호출하고 양쪽 last-value를 보존한다.
- 최초 callback 전 null, byte 경계값, null callback·status, callback별 예외, 등록 부분 실패 정리, 동일 listener 제거와 실패 후 재시도를 fake로 검증했다. 최초 검사에서는 단일 callback 생성자에 null engine callback 검증을 잘못 적용해 실패했고, 다음 통합 실행에서는 compile-only 어댑터가 host fake보다 먼저 로드되어 `NoSuchFieldError: speedResult`가 발생했다. 단일 callback 경계를 바로잡고 MICOM 검사 classpath에서 host fake 우선순위를 적용한 뒤 재실행했다. 마지막 API 17 검사와 전체 suite는 통과했다.
- `sh prototype/hscan-read/check.sh`, `sh prototype/micom-read/check.sh`, `python3 scripts/checks.py host --output /tmp/js-api-host-mil-observer-20261123-final-2.json` 순서로 실행해 모두 통과했다. 최종 통합 JSON은 모듈 8개 exit code 0, 0 failed를 기록한다. API 17 컴파일과 호스트 fake 검증이며 실제 OEM callback·등록 성공, 일반 앱 접근, byte 코드의 의미·신선도 및 실차 값은 미확인이다. 실행 경로가 ADB를 부르지 않음을 각 실행 전 확인했고, ADB·서버·기기·차량 시험은 하지 않았다. 이 단위는 완료되어 idle이고 전체 목표는 active다. 추정 목표 이탈률은 0%다.

### 2026-11-23 점화 관찰과 속도 리스너 수명주기

- 두 observer가 등록 시 잠금을 보유한 채 다른 스레드 콜백 완료를 기다리는 가짜 관리자에서 각각 500ms 내 콜백을 처리하지 못하는 현상을 수정 전에 재현했다. 등록·해제 OEM 호출을 잠금 밖으로 옮기고 등록 중 종료를 등록 완료 후 정리하도록 변경했다. 해제 실패는 재시도할 수 있다. 동기 콜백, 등록·해제 중 다른 스레드 콜백 및 별도 스레드의 등록·종료 경합을 가짜 관리자로 확인했다. ADB 비호출 경로 확인 후 API 17 컴파일과 통합 host 검사 8개가 통과했다. 실제 OEM의 스레드·콜백 동작은 미검증이며 목표는 active다. 각 묶음의 추정 이탈률은 약 0%다. [소비 계약](prototype/micom-read/README.md#점화-콜백-관찰)

- JS V119 다운로드 메뉴의 BCM 전원 리스너 등록·해제와 `onIgnitionChanged(Z)` 발췌, JS 공조 앱의 관리자 획득 호출을 근거로 `IgnitionObserver`를 구현했다. 최초 콜백 전 null과 수신한 boolean을 구분한다. [계약과 근거](prototype/micom-read/README.md#점화-콜백-관찰)
- 기존 MICOM 속도 관찰의 등록 중 종료, 부분 등록 및 해제 실패 후 정리 재시도를 보완했다. 비교 시스템의 속도 경로는 JS 실차 동작 근거가 아니다.
- 실행 경로에 ADB 호출이 없음을 확인한 뒤 API 17 소비 컴파일과 가짜 관리자 기반 점화·속도 수명주기 검사를 포함한 host suite 8개가 통과했다. 실제 앱 빌드·설치, OEM 연결·권한, 차량 콜백과 값의 의미·최신성은 미검증이다. 전체 목표는 active이며 추정 목표 이탈률은 각 묶음 약 0%다.
- MICOM 속도 콜백의 마지막 정수 원값을 `getLastSpeedRaw()`로 제공한다. 최초 콜백 전 null을 반환하고 HSCAN 조회·OEM 속도 getter와 별도로 유지한다. API 17 컴파일과 가짜 콜백 검사를 포함한 host suite 8개가 통과했다. 최초 컴파일에서 Java 7 이름 참조 오류가 발생해 수정한 뒤 전체 검사를 다시 통과했다. 이 묶음의 목표 이탈률은 약 0%다.
- 다음 실질 단위는 점화와 속도 소비 흐름에서 등록·해제의 실제 OEM 런타임 제약과 앱 통합에 필요한 근거를 확인하고, 독립 기능에 직접 필요한 부분을 구현한다. 점화와 속도를 한 표본으로 결합하거나 단위·최신성을 추정하지 않는다.

### 2026-11-23 소비 앱 패키징 경계

- 기존 API 소비 fixture와 HSCAN·MICOM JAR을 Android Build Tools 35.0.0의 D8 및 aapt로 임시 비서명 APK에 패키징했다. API 17 DEX 035, 두 API 및 소비 클래스 포함, OEM·Android 구현 클래스 제외, 양쪽 모듈 manifest와 fixture 선언의 일치, 패키징된 필수 공유 라이브러리·권한·최소 SDK 선언을 검사했다. 검사 대상 APK는 임시 파일이며 종료 시 삭제된다. 실제 저장된 MICOM JAR을 사용해 ADB 비호출 경로 확인 후 통합 host 검사 8개가 통과했다. 도구가 없는 환경에서는 패키징 검사 생략을 출력한다. Gradle manifest merger, APK 서명·설치, OEM 접근과 차량 동작은 미검증이다. 목표는 active이고 각 작업 묶음의 추정 이탈률은 약 0%다. 다음에는 실제 소비 앱의 빌드 체계와 연결할 때 manifest 병합 및 서명 조건을 해당 앱 기준으로 확인한다.
- 점화·속도 관찰에 사용할 [MICOM API 17 JAR](prototype/micom-read/artifacts/micom-read-20261123.jar)과 재현 빌드 경로를 추가했다. OEM 서명은 빌드에만 사용하고 JAR에서 제외한다. 실제 산출물과 HSCAN JAR을 함께 사용한 독립 소비 코드의 API 17 컴파일 및 가짜 adapter·manager 기능 검사를 실행했다. ADB 비호출 확인 후 통합 host 검사 8개가 통과했다. JAR SHA-256은 `d25f2942a66feb53cd8c1292d1203effa995c842813aa9fb0efc55a546a2b39c`다. APK 빌드·manifest 병합 및 OEM·실차 동작은 미검증이며 전체 목표는 active다. 각 묶음의 추정 목표 이탈률은 약 0%다. [소비 계약](prototype/micom-read/README.md#소비-앱-연동)
- HSCAN RSS helper의 최소 OEM 서명으로 별도 컴파일 전용 JAR을 생성하도록 했다. 실행용 HSCAN JAR에 OEM 클래스를 포함하지 않고, 두 JAR을 사용한 API 17 소비 컴파일과 가짜 status 검사를 통과했다. 컴파일 전용 서명은 APK에 포함하지 않으며 실제 OEM 클래스의 대체 구현이 아니다.
- provider 읽기와 관찰 API를 함께 담는 API 17 JAR 생성 경로를 추가했다. 패키징된 JAR을 사용하는 소비 컴파일과 가짜 resolver 기반 조회·관찰 어댑터 검사를 통합 host suite에 연결했다.
- 호스트 실행 경로의 ADB 비호출을 확인한 후 통합 검사 8개가 모두 통과했다. 실제 Android 앱의 패키징·manifest 병합, 설치, OEM 라이브러리·provider 접근, 차량 값과 알림은 미검증이다. 목표 이탈률은 약 0%다. 다음 실질 단위는 API 소비에서 확인 가능한 미완성 기능 또는 근거가 충분한 차량 기능을 선정한다.
- TAppService 소비 API의 `close()` 해제와 동시 `bind()`가 같은 `ServiceConnection`에서 경합할 수 있는 경계를 수정했다. bind/close를 직렬화하고 세대가 다른 callback을 무시하도록 해, 해제 완료 전에 새 바인딩이 기존 해제에 포함되는 상황을 막는다. application context가 null이면 전달된 context를 사용하고, unbind 실패 시 같은 연결 참조를 보존해 `close()` 재시도를 허용하며 정리 성공 전 새 bind를 거부한다. fake Context로 경합, 오래된 callback, null application context, unbind 실패·재시도를 확인했다. API 17 Java 7 컴파일과 TAppService host lifecycle fake가 통과했고, 현재 코드 기준 통합 host suite 8개도 모두 통과했다. ADB 비호출 경로를 확인했으며 실제 Binder 서비스·기기 동작은 미검증이다. 목표 이탈률은 0%다.
- ProviderReader의 반환 계약에서 `DENIED`·`ERROR` 상태만으로는 조회 실패 원인을 소비자가 확인할 수 없던 점을 보완했다. `Result.cause`에 조회·행 읽기 예외를 보존하고 cursor 종료 예외는 `closeFailure`로 분리했다. query, row iteration, 권한 거부, close 단독 실패와 query+close 동시 실패를 fake로 확인했다. API 17 소비자 컴파일, provider 및 observer adapter fake 검사가 통과했고 ProviderReader 로직 검사 58개가 통과했다. 현재 코드 기준 통합 host suite 8개도 모두 통과했다. 실제 provider 접근·차량 데이터는 미검증이다. 이번 단위 노력은 API 소비 오류 원인 전달에 직접 한정된다.

1. HSCAN 독립 조회 API의 반환값 단위·최신성, OEM getter의 0/오류 의미는 실차 증거가 생기기 전까지 미확인으로 둔다. 묶음 조회는 동시 표본으로 취급하지 않는다.
2. HMD5 정본에서 raw-to-parser 경로와 framing/profile/field mapping을 직접 확인하기 전에는 로컬 원시 API를 raw byte stream으로만 유지한다. 별도 runtime capture는 펌웨어 식별과 기대값 출처를 그 자료에 귀속해 기록하고 HMD5 정적 근거와 섞지 않는다. OS 연결이 무기한 정지할 때의 자원 누적 한계도 유지한다.
3. JA-18/JA-19의 2026-11-25 임시 등록 시험 APK는 삭제했다. 해당 APK 경로·해시와 설치 안내를 제거했으며, 같은 시험 산출물의 재빌드와 실행 절차 제공은 별도 승인 전까지 보류한다.
4. 순간 연비의 단위 라벨·실차 환산·0/-1 의미 및 freshness는 미확인으로 유지한다. JS 음악 앱의 MIL callback descriptor와 등록·해제·연료 상태 소비 근거는 보존 발췌에서 확인했고, raw byte observer를 기존 HSCAN API에 구현했다. 생산자 구현·실차 값 의미와 일반 앱 접근은 미확인이다. 저장소에는 실제 소비 앱 프로젝트가 없어 실제 app build/manifest 병합도 남아 있다.
5. 다음 API 추가는 HMD5 정본에서 호출·descriptor·권한·입력과 읽기 전용 경계를 직접 확인한 뒤 판단한다. 과거 JS 앱 호출은 출처 이력으로만 보존한다. RSS helper의 listener 수명주기나 추가 signal mapping은 현행 HMD5 근거가 생길 때까지 미확인이다.
6. 주요 단위마다 목표 이탈률을 재평가한다. 30% 초과 시 중단하고 감시 세션에 인계한다.

## 이력 보존

회차별 결과와 근거는 [조사 기록표](20_documents/investigation_log.md)에 있다. 반복된 진행 메모는 [정리 전 전체 이력](todo_history_2026-11-22.md)에 원문 그대로 보존했다. 일부 추출·복원 중간 파일은 임시 폴더에만 있어 이 문서들이 모든 작업의 완전한 재현을 보장하지는 않는다.

## 2026-11-25 JA-1 자산 이관 및 MICOM 검사

`nav_5gen/firmware/DAUDIOPLUS/kor/js/update/system/snapshot.sparse.img` (SHA-256 `bb2ec34f987fec839b217a361c70ff88dc3d8465503a9c1c56b02dac038b650c`)에서 JS V119 `/app/HKMC_TAppService.odex`와 `/app/HKMC_TAppVRM.odex`를 `assets/`로 이관했다. 파일 크기와 SHA-256은 각각 3,473,392 bytes / `724a34efe8923dbd6edc0e9fa187ee441427574eb6af043375c7267b5d231cb8`, 1,838,232 bytes / `961572ee3b29443b1ade7175f9fae731911bda2387d7bb7f39ae622b636de600`이다. 변환한 raw 이미지는 `build/tmp/`에서 사용 후 제거했다. `python3 scripts/checks.py host --output build/results/vehicle-api-host-20261125-ja1-final.json`은 10 checks, 0 failed다. Antigravity가 보고한 MICOM `raw initial callbacks` 실패는 재현되지 않아 코드 변경은 하지 않았다. ADB·설치·기기·실차 시험은 하지 않았다. Paca JA-1을 완료한 뒤 현재 Todo 중 다음 항목을 확인한다.

## 2026-11-25 JA-6 소비자 SDK JAR 및 Binder 계약

`VehicleApiClient`에 in-process `VehicleApi`와 명시적 Bound Service 연결 경로를 추가했다. `ApiService`는 real 또는 fake `VehicleApi`를 내보낼 수 있고, source 상태·신호 조회·구독 및 close를 같은 소비 계약으로 제공한다. Binder response header 순서를 고쳤고, primitive·배열 및 Provider 요약·진단 broadcast·Bluetooth 이벤트를 태그 기반으로 직렬화한다. 지원하지 않는 payload는 `IPC_VALUE_UNSUPPORTED` 오류로 반환한다.

`prototype/vehicle-api-integration/build-sdk.sh`가 core·integration과 필요한 prototype runtime classes를 API 17/Java 7로 컴파일해 `build/artifacts/js-api-sdk-api17.jar`를 만든다. JAR만 소비 classpath에 둔 외부 consumer fixture가 real/fake in-process API와 bound-service query·subscribe 사용법을 컴파일한다. JAR class 목록에서 `com/hkmc/` OEM compile-only stub 및 `android/` framework class 정의가 없음을 확인했다. `python3 scripts/checks.py host --output build/results/vehicle-api-host-20261125-ja6-final.json` 결과는 10 checks, 0 failed이며 integration 호스트 검사는 902 assertions를 통과했다.

호스트 검사는 Android 프로세스 간 Binder runtime, 앱 서비스 권한·manifest 설정, 설치·기기·실차 값과 동작을 검증하지 않는다. 실제 앱 서비스 host는 자신의 `ApiService` subclass를 manifest에 등록하고 접근 정책을 설정해야 한다. JA-6 완료 시점에 확인한 Paca 상태에는 다음 Todo 항목이 없었다.

## 2026-11-25 JA-7 제어 요청 계약 및 후킹 후보

읽기 전용 `VehicleApi`와 분리된 `VehicleControlApi`·`CommandRequest`·`CommandResult` 계약을 추가했다. `FakeVehicleAdapter`에서만 opt-in 검증, dry-run, 요청 시뮬레이션, 설정 가능한 거부·실패를 제공하며 `RealVehicleAdapter`에는 명령 전송 구현이 없다. API 17 소비자 예제와 SDK JAR 소비자 fixture가 새 계약을 컴파일한다.

후킹 후보를 비교 빌드의 Binder listener, abstract MICOM socket, Nemesis preload, 엔지니어 JNI/ioctl 및 ServiceManager 경계로 요약했다. DATC/PGS/차량 옵션 설정과 진단 송신은 JS 근거가 확정되지 않아 실행 command ID로 공개하지 않았다. Bluetooth action/Binder는 JS 앱 정적 후보이나 서비스 접근과 효과는 미확인이다. 상세 ABI·진입 조건·근거 등급은 [`@memory/vehicle_control_api_hooks_2026-11-25.md`](@memory/vehicle_control_api_hooks_2026-11-25.md)에 있다.

`python3 scripts/checks.py host --output build/results/vehicle-api-host-20261125-ja7-final-2.json`: 10 checks, 0 failed. 코어 53개와 통합 902개 host assertion, API 17 consumer 컴파일, SDK JAR 및 APK 빌드·서명 검사가 통과했다. SDK JAR SHA-256은 `279cd2f2478f91889e798f26085a6b188e8d53adb5b9f057e5aa9b1d6cb55a9a`이다. 이는 호스트 Fake·컴파일 결과이며 Android Binder runtime, 일반 앱 권한, hook, 설치, 실차 동작은 검증하지 않았다. ADB·차량 접근은 하지 않았다.

## 2026-11-25 JA-8 서비스·SDK 배포 및 실차 수집 동기화

`TesterApiService`를 tester APK에서 exported bound service로 제공하고 `org.jsapi.tester.permission.BIND_VEHICLE_API` signature 권한으로 보호했다. Tester 화면과 별도 consumer 데모가 명시적 컴포넌트로 연결되며, 두 APK는 한 번의 빌드에서 만든 동일 signer를 사용한다. `hscan-tester/check.sh`는 API 17 manifest, 서비스 권한, consumer permission request, package name, 두 APK의 signer 일치를 검사하고 `checks.py host`에 연결했다.

`adb-collect`는 명시된 serial의 `run-as`로 최신 tester JSON을 가져와 정확한 12개 source와 46개 signal ID, 허용 상태·오류 코드·단위·값 유형 및 고정 메타데이터를 확인하고 나머지 필드는 저장하지 않는다. `README.md`와 tester README에 SDK·APK 페어 빌드와 사용자 비root ADB 절차를 정리했다.

`python3 scripts/checks.py host --output build/results/vehicle-api-host-20261125-ja8-final.json`: 11 checks, 0 failed; integration 902 assertions 통과. SDK JAR SHA-256 `8f1ea8f8b5dc863d24a43fcb704784410c2461c5cc8187eb2a0379c9fb9b9b92`. Tester APK SHA-256 `df48525f9a0cf5c2d3c7d63c1c7d96347582170db89f0f04aa975bc638258d20`; consumer APK SHA-256 `3850a742d9820f8aa1caab5b6f857cf6c4c373ed9123e5ff9475198121749e3b`; API 17 signing checks and matching signer SHA-256 `82bd523b77e7b347746628dcc2c0202420db4763ce1c4b45d3dd3edc07a326a3` passed. Synthetic sanitizer smoke check accepted the complete catalog, stripped arbitrary values/fields, and rejected an unknown signal ID. ADB, installation, Android Binder runtime, vehicle access and signal meaning/freshness were not verified. At that point Paca JA-8 was Done with no open follow-up tasks; JA-11 was added afterward.

## 2026-11-25 JA-11 V119 domain access probes

Climate and NMode sources probe service candidates found in preserved app manifests and report service/permission/ABI outcomes without assuming unverified getter or Binder contracts. Body checks the preserved `RsaPowerManager$2.onDoorStateChanged(int,int):void` signature but has no verified external BCM listener path. BT widget times are nullable `Long` and `invisible` is nullable `Boolean`. These are historical access/signature probes; they do not deliver vehicle values or callbacks and do not establish an HMD5 contract.

`python3 scripts/checks.py host --output build/results/vehicle-api-host-20261125-ja11-final.json`: 12 checks, 0 failed; integration 911 assertions passed. API 17/Java 7 compilation, Fake scenarios, SDK JAR, Tester/consumer package checks and diagnostic sanitizer passed. Tester APK SHA-256 is `3e5a4bc5d1e7e3b42747b6cafa8a0811e290d0f3f904448e0a0a0e1371d4e37a`; consumer APK SHA-256 is `824021090b8e64749e0cc5ded099e86f71568766fc8776552217a5b1a87b3fbc`; both use signer SHA-256 `7a2fed1d811876c5ee8934fef20a1dded0bc25e07d938a0b8c04683eefb7a41e`. SDK JAR SHA-256 is `81110a2c4db8ecefee5e11961f88e760b2bb47e6ad403e4a53b9f972225f60d2`. No install, Android runtime, ADB, or vehicle check was performed.

Paca JA-11 is Done for its domain-specific access/signature probes and then-current host checks. Its child JA-14 remains In Progress for user-provided runtime evidence; that evidence would be a separate source and does not establish the HMD5 static contract. The user-run Tester flow is not performed in this audit, and Codex does not run ADB or call the vehicle.

## 2026-11-25 JA-12 VehicleControlApi fail-closed adapter

`RealVehicleAdapter` now implements the separate `VehicleControlApi`. Requests without explicit opt-in return `DENIED / OPT_IN_REQUIRED`; opted-in dry-runs return `DRY_RUN` without an OEM call; non-dry-run requests return `UNSUPPORTED / API_MISMATCH` while no command ABI is verified. This does not implement a real vehicle-control route. Current HMD5 call, permission, and input evidence remains unverified.

`python3 scripts/checks.py host --output build/results/vehicle-api-host-20261125-ja12-final.json` passed 12 checks, 0 failed. Core API 17 and consumer compilation passed, core Fake checks passed 58 assertions, and integration checks passed 911 assertions. The SDK JAR includes the adapter and request contract classes; SHA-256 is `b8317aca3f16dcf677e3f45e6ff732b7db32b5514153ec131e81ec3aa286bb02`.

Paca `Overview/JA-12 VehicleControlApi 요청 어댑터 진행 결과` records the implementation and limits. Paca JA-15 and JA-12 are Done within their recorded scopes: preserved-candidate ABI audit, fail-closed request contract, and then-current host/API 17 checks. Those results do not verify current HMD5 command ABI, permissions, runtime or vehicle effects. They do not create version-based path or check-skip conditions. No ADB or vehicle call was made.