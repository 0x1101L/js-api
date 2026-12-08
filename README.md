# js-api

벨로스터 JS 실차와 해당 내비 펌웨어를 기준으로, Android 4.2.2 / API 17에서 읽기·관찰·동작·수정에 사용할 수 있는 시스템 API와 진입점을 조사하고 작은 검증 가능한 연결 모듈로 정리하는 독립 프로젝트입니다.

## 차량 데이터 플러그인

JS·PD·JSN 선택, 공통 상태와 신호 구독, 최신 원시 스냅샷의 계약은 [플러그인 명세](10_specification/vehicle_plugin.md)에 있다. 처음 연결할 때는 [앱 연동 가이드](20_documents/vehicle_plugin_integration.md), 메서드와 상태를 확인할 때는 [API 레퍼런스](20_documents/vehicle_plugin_reference.md), Tester에서 입력을 확인할 때는 [디버깅 가이드](20_documents/vehicle_plugin_debugging.md)를 참고한다.

## 현행 펌웨어 기준

현재 정적 분석의 단일 입력은 [HMD5 Gen5 OEM system 이미지](10_specification/current_hmd5_baseline_2026-11-26.md) `/Users/horyeong/projects/car/hmd5gen/avd/research/avd_lab/oem-system/system.ext4`이며 SHA-256은 `b67e593dac04b4102a06d0f8eb2a5208724cf1a90243b7b150e55a0ca67dafda`입니다. 이 파일은 정적 분석 입력이며 실차 설치본과의 동일성이 확인된 것은 아닙니다. 다른 이미지에서 유래한 코드·해시·로그는 보존된 출처 기록이고 현행 HMD5 ABI/권한 근거가 아닙니다. HMD5에서 직접 확인되지 않은 기능은 미확인으로 남기며, 이전 빌드 표기만으로 코드 실행을 나누거나 검사를 생략하지 않습니다.

현재 HMD5 분석에서 확인한 내비 TBT 및 iAP2/미디어 범위와 접근·표시 한계는 JA-23 기록에 있습니다. HSCAN, MICOM, 공조, 차체, N Custom, Provider, Broadcast, TAppService 및 socket prototype은 현행 HMD5 호출·권한·입력이 확인되기 전까지 검증 후보입니다. 호스트/Fake 검사는 프로젝트 코드만 확인하며 HMD5 runtime이나 실차 동작을 입증하지 않습니다.

## 통합 SDK와 차량 점검

`vehicle-api-core`와 `vehicle-api-integration`은 기존 API 17 프로토타입과 공조·차체·N모드 앱 표면·미디어/Bluetooth 경로를 공통 `VehicleApi`에 연결합니다. 통합 진단은 다음 12개 source ID의 상태와 신호 상태를 수집합니다.

`hscan-read`, `micom-read`, `provider-read`, `provider-observe`, `hscan-diagnostic-broadcast`, `tappservice-read`, `hscan-mux-read`, `nmode-performance`, `climate-datc`, `body-bcm`, `nmode-app-surface`, `media-bluetooth`.

`climate-datc`와 `nmode-app-surface`의 컴포넌트 이름, `body-bcm`의 callback 서명은 과거 분석에서 얻은 probe 후보입니다. 그 구성요소가 HMD5 이미지에 있는지와 외부 접근 권한·계약은 확인되지 않았습니다. 연결·반사 결과만으로 공개 getter, listener 또는 차량값을 주장하지 않으며, 현재 이 source들은 실제 차량 신호를 보장하는 API가 아니라 접근 경계를 표시하는 진단 후보입니다.

`media-bluetooth`의 BTAudio widget 이벤트는 현재 위치·전체 길이를 `Long`, `invisible` extra를 `Boolean`으로 보존합니다. 모든 extra는 선택 값이며 누락된 값은 null로 유지합니다.

`js-api-sdk-api17.jar`는 외부 앱이 API 17 / Java 7 소비자 코드를 컴파일할 때 사용하는 SDK 산출물입니다. `prototype/hscan-tester`는 통합 진단 화면과 `org.jsapi.tester.TesterApiService` 바인딩 호스트를 포함합니다. 별도 consumer 데모는 명시적 컴포넌트로 서비스에 연결해 source 상태와 `hscan.speed` 상태를 조회합니다. 샘플 서비스는 `org.jsapi.tester.permission.BIND_VEHICLE_API` 서명 권한으로 보호되며, 두 APK는 같은 빌드에서 생성한 키 쌍으로 설치해야 합니다.

아래 기본 빌드는 일회용 키를 사용합니다. AOSP 서명 시험본을 만들려면 Paca의 「Tester APK 빌드 서명 및 시험 조건」에 기록된 공개 Android 4.2.2 플랫폼 시험키와 인증서 해시를 대조하고, Tester와 consumer를 같은 키로 V1 서명한 뒤 API 17 기준으로 검증합니다. 서명과 호스트 검사는 HMD5의 실행 또는 ABI 검증과 별개입니다.

```sh
sh prototype/vehicle-api-integration/build-sdk.sh build/artifacts/js-api-sdk-api17.jar
sh prototype/hscan-tester/build.sh build/artifacts/js-api-vehicle-tester-YYYYMMDD.apk
python3 scripts/checks.py host --output build/results/vehicle-api-host-YYYYMMDD-ja8-final.json
```

Tester 빌드는 두 번째 인자를 생략하면 tester APK와 같은 디렉터리에 `js-api-vehicle-tester-YYYYMMDD-consumer.apk`를 함께 생성합니다. 매 빌드마다 새 임시 테스트 키를 만들기 때문에 이전 설치를 업데이트하는 서명으로 사용할 수 없습니다. 실차 앱 간 Binder 연결을 확인하려면 같은 실행에서 생성된 두 APK를 설치하고, consumer 앱에서 연결 버튼을 누릅니다. 앱은 신호 값 대신 source 및 신호 상태만 표시합니다. 다른 임시 키로 서명한 tester가 이미 설치되어 있으면 업데이트가 거부될 수 있습니다. 기존 tester의 private 진단 파일이 필요하면 먼저 수집하고, 패키지 교체 방법은 사용자가 결정합니다.

차량 사전 점검을 마친 뒤 아래 순서에서 tester APK를 설치합니다. 앱 간 Binder 데모도 확인할 때는 같은 빌드에서 생성된 consumer APK도 설치합니다.

차량에서 사용자가 실행하는 순서는 다음과 같습니다. `YOUR_SERIAL`은 본인이 확인한 ADB serial로 바꾸고 각 `--output`에는 아직 존재하지 않는 결과 파일 경로를 지정합니다.

```sh
python3 scripts/checks.py adb-preflight \
  --serial YOUR_SERIAL \
  --conditions "정차 상태, 시동 상태와 시험 조건 기록" \
  --output build/results/js-api-adb-preflight-YYYYMMDD.json
adb -s YOUR_SERIAL install build/artifacts/js-api-vehicle-tester-YYYYMMDD.apk
adb -s YOUR_SERIAL install build/artifacts/js-api-vehicle-tester-YYYYMMDD-consumer.apk
```

consumer APK 설치는 앱 간 Binder 데모를 실행할 때만 필요합니다. 다른 임시 키로 서명한 tester가 이미 설치되어 있으면 업데이트가 거부될 수 있습니다. 기존 tester의 private 진단 파일이 필요하면 먼저 수집하고, 패키지 교체 방법은 사용자가 결정합니다.

앱을 열고 정차 상태에서 **전체 차량 API 경로 진단 및 JSON 저장**을 한 번 누릅니다. 화면에 표시된 결과 파일을 수집합니다. 이후 신호 상태가 더 들어온 뒤 새 덤프가 필요하면 **현재 상태 JSON 다시 저장**을 누르고 새로 표시된 파일을 사용합니다.

```sh
python3 scripts/checks.py adb-collect \
  --serial YOUR_SERIAL \
  --conditions "정차 상태, 시동 상태와 시험 조건 기록" \
  --output build/results/js-api-adb-collect-YYYYMMDD.json
```

`adb-collect`는 기본적으로 가장 최근의 `vehicle-api-diagnostic-<timestamp>.json`을 앱의 private `files/`에서 `run-as org.jsapi.tester`로 읽습니다. 특정 파일을 지정하려면 `--file vehicle-api-diagnostic-<timestamp>.json`을 더합니다. 수집 결과는 12개 source ID와 46개 진단 signal ID, 허용된 상태 메타데이터를 확인하며 신호 값, Provider 행, Binder 문자열, raw socket payload는 저장하지 않습니다. `adb-preflight` 결과에는 빌드 식별 속성이 포함될 수 있으므로 공유 전에 검토합니다.

`checks.py host`는 API 17 컴파일과 Fake 호스트 경로를 확인합니다. APK 서명 검사는 패키지 형식·서명자를 검증하지만 실제 Android 프로세스 간 Binder 실행, 차량 권한, 설치 성공 또는 신호 의미와 최신성을 확인하지 않습니다. `adb-preflight`의 성공도 앱 접근이나 차량 데이터 수신을 뜻하지 않습니다. 실차 설치와 ADB 수집은 사용자가 직접 수행하고, 결과는 조건과 함께 Paca JA 작업에 기록합니다.

Dashboard 소스와 메모리는 프로젝트 종속성으로 가져오지 않습니다. 현재 프로젝트는 차량 제공 정보와 로컬 펌웨어의 JS 전용 자료를 출발점으로 삼고, 실차에서 직접 읽은 정보와 이미지에서 추정한 정보를 구분합니다. 다른 차량·지역·세대의 자료는 비교 자료로만 표시하며 JS 지원 근거로 승격하지 않습니다.

프로젝트 전체 목표와 진행 상황은 [프로젝트 현황판](20_documents/project_status_dashboard.md)에서 먼저 확인할 수 있습니다. 회차별 결과·근거·미확인 사항은 [조사 기록표](20_documents/investigation_log.md)에 모았습니다. 긴 진행 이력 원문은 [조사 기록표의 보관 안내](20_documents/investigation_log.md#보존과-검증의-한계)에서 찾을 수 있습니다.

현재 구현된 데이터 경로는 [기존 데이터 로직](12_logic/current_data_paths_2026-11-22.md)과 [프로토타입 호출·수명](12_logic/prototype_lifecycle_2026-11-22.md), 독립 API와 점검 앱의 예상 구조는 [기획](11_plan/plan_2026-11-22_api_tester.md)과 [구성 보고서](20_documents/api_tester_design_report_2026-11-22.md)에서 확인합니다. 두 문서의 미래 구조는 설계 제안입니다.

Dashboard에서 활용 중인 신호와 처리 경험은 [지속 추적 참고 장부](12_logic/dashboard_value_reference_2026-11-22.md)에 정리합니다. API 설계·검증 시 소스와 실차 근거 수준을 구분해 갱신합니다.

프로젝트 목표와 완료 기준은 [목표 명세](10_specification/project_goal.md), 실행 순서와 검증 게이트는 [활성 계획](11_plan/plan_2026-11-21_js_api.md), 읽기 쉬운 조사 결과는 [API 접근성 보고서](20_documents/api_access_report_2026-11-21.md), 현재 단계와 다음 행동은 [todo.md](todo.md)를 봅니다.

차량 설정·진단 provider의 읽기·변경 감시 코드는 [provider 조회](prototype/provider-read/README.md)와 [ContentObserver](prototype/provider-observe/README.md) 프로토타입에 있다. [HSCAN 어댑터](prototype/hscan-read/README.md), [HSCAN 로컬 소켓](prototype/hscan-mux-read/README.md), [MICOM](prototype/micom-read/README.md)은 차량 신호 조회·관찰 후보를 연결한다. [진단 완료·공회전 broadcast](prototype/hscan-diagnostic-broadcast/README.md)와 [텔레매틱스 Binder 읽기](prototype/tappservice-read/README.md)도 API 17 모듈로 정리했다. 각 문서는 호스트 검사와 차량 런타임 검증을 구분한다. 가능한 JS 펌웨어 경로를 계속 조사하며, 검증되지 않은 기능을 불가능하다고 미리 제외하지 않는다.

MICOM의 속도 읽기와 속도·기어·주차 상태 관찰 코드는 [MICOM 읽기 프로토타입](prototype/micom-read/README.md)에 있다. 현재 HMD5 이미지에서 이 서비스 계약·권한·입력은 확인되지 않았으므로 구현은 검증 후보로만 다룬다. compile-only stub은 앱 결과물에 포함하지 않으며, API 17 컴파일은 실차 Binder 접근이나 이벤트 수신을 확인하지 않는다.