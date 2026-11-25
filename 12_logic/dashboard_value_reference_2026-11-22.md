# Dashboard 값 활용 경험: JS API 참고 장부

2026년 11월 22일에 Dashboard 작업 트리의 소스를 읽어 정리했다. 기준 HEAD는 `8a7fd6f`이며 작업 트리에 미커밋 변경이 있었다. 아래 링크는 고정 스냅샷이 아닌 현재 파일을 가리키므로 이후 변경될 수 있다. 이 장부는 JS API의 **지속적인 참고자료**이며, Dashboard가 값을 사용한다는 사실과 보유 JS 실차에서 값·단위가 검증됐다는 사실은 다르다. 이번 점검은 코드 확인이며 실차 실행·재현 시험은 하지 않았다.

## 지속 추적 기준

신호를 추가하거나 API 계약·변환·검증 결과를 바꿀 때 이 표의 입력, 소비, 값 처리, 근거 수준, API 적용안과 다음 확인을 갱신한다. 기준일·Dashboard 버전/작업 트리 상태, 파일 위치, 해당 JS 차량·빌드·수집 상황, 실제 표본의 존재 여부를 함께 기록한다. 동일한 번호·코드가 다른 차량이나 빌드에서 같은 의미라고 가정하지 않는다. 원본 실행 기록을 확보하지 못한 과거 경험은 **경험 참고·원본 미확인**으로 두며 실차 검증 완료로 승격하지 않는다. 새 신호 후보와 아직 살펴보지 않은 Dashboard 신호를 계속 추가한다.

## 현재 확인된 연결과 적용안

| 값·기능 | Dashboard 소스에서 확인한 사용 | JS API·점검 앱에 적용할 예상 | 미확인·근거 |
|---|---|---|---|
| 점화·수집 수명 | BCM 점화 상태를 조회·구독하고, 점화 변화에 따라 HSCAN 수집을 시작·중지한다. Activity 재개·일시정지에서 수집기를 시작·중지한다. | 점화 상태와 API 연결 상태를 분리하고 수집이 점화 조건 때문에 중지된 경우 점검 앱에 표시한다. 앱 화면 수명과 공통 수집 세션의 관계는 결정 후 시험한다. | 대상 차량의 API 접근과 실차 수신은 이번에 확인하지 않았다. [수집기](../../dashboard/js/apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/VehicleDataClient.java), [Activity](../../dashboard/js/apps/dashboard/src/main/java/com/veloster/dashboard/DashboardActivity.java) |
| 속도·단위 | 속도 callback과 별도 단위 입력을 조합하며 단위 이벤트가 오래된 속도의 수신 시각·횟수를 새로 만들지 않도록 처리한다. | 속도 원시값·단위·각 입력의 수신 시각을 별도 보관하고, 단위만 바뀐 경우 차량 속도를 새로 수신한 것처럼 표시하지 않는다. 초기 0과 실제 수신을 구분한다. | 소스의 단위 처리와 실제 JS 차량의 일치는 별도 근거가 필요하다. [Telemetry](../../dashboard/js/apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/Telemetry.java), [수집기](../../dashboard/js/apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/VehicleDataClient.java) |
| 현재값·마지막 유효값 | JS 경로는 수신·유효·변경 시각과 출처를 구분한다. 일부 빠른 신호는 2초, 일반 표시는 60초 기준을 사용하고 외기·TPMS는 시간만으로 만료하지 않는 별도 정책이 있다. | API에 현재 유효값·마지막 유효값·수신/유효 시각을 구분해 제공하고, 앱은 마지막 값과 오래됨을 함께 표시한다. Dashboard 기준 시간은 기존 UI 정책의 참고값이며 API의 확정 기본값이 아니다. | 신호별 갱신 특성·시동 전환 시 초기화와 실차 수신 주기를 확인해야 한다. [Telemetry](../../dashboard/js/apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/Telemetry.java) |
| 냉각수·오일·외기·흡기 | N 모드 온도 callback과 JS 디코더 내 개별 입력·변환 코드가 존재한다. | 온도 종류별로 API를 나누고 원시 입력, 변환값, 단위, 값 상태와 출처를 보관한다. 임의의 하나의 온도 API로 합치지 않는다. | 오일 등 변환·단위·지원은 실제 JS에서 별도 확인. 디코더에서 `0x14`는 함수 시작 조건에서 반환되므로 아래 외기 처리 분기 존재만으로 그 분기의 실행을 주장할 수 없다. [수집기](../../dashboard/js/apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/VehicleDataClient.java), [JS 디코더](../../dashboard/js/apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/js/JsTelemetryDecoder.java) |
| RPM·토크·출력·부스트 | N 모드 callback으로 RPM·가속도 등을 받아 계산 경로를 사용한다. Telemetry는 입력 조건과 버전을 대조해 계산값 유효성을 판정한다. JS 디코더에도 파워트레인 처리 코드가 있다. | 원시 입력과 계산값을 구분하고 계산에 사용한 입력별 시각·유효 조건과 계산 경로를 표시한다. 어느 경로를 우선할지는 대조 후 정한다. | JS 디코더의 `0x08`은 진입 즉시 반환되어 아래 RPM 처리 분기는 해당 조건에서 도달하지 않는다. 존재하는 계산식이 실차에서 실행·정확하다는 뜻은 아니다. [Telemetry](../../dashboard/js/apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/Telemetry.java), [JS 디코더](../../dashboard/js/apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/js/JsTelemetryDecoder.java) |
| 변속·실제 단수·주행 모드 | 선택 위치와 단수 입력을 시간과 상태 변화에 따라 조합하고, 주행 모드는 별도 상태로 관리한다. 선택이 바뀌면 이전 단수를 지운다. | P/R/N, D/M, 실제 단수, 주행 모드를 별도 API 필드로 제공한다. 입력의 수신 시각·조합 조건과 유효성을 노출하고 변속 요청만으로 실제 단수를 추정하지 않는다. | 조합 로직은 PD 출발 코드이며 JS의 모든 코드값·실차 동작을 이번에 검증하지 않았다. [기어 처리](../../dashboard/js/apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/js/JsGearState.java), [JS 디코더](../../dashboard/js/apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/js/JsTelemetryDecoder.java) |
| TPMS | JS 디코더는 4개 바퀴 값을 각 위치별로 처리하고 상태·단위 조건을 확인한다. Telemetry에는 별도 보유 정책이 있다. | 바퀴별 값·단위·원시 상태·마지막 수신을 별도로 제공한다. 하나의 바퀴만 갱신됐을 때 전체가 동시 측정된 것처럼 표시하지 않는다. | 값·상태 코드와 센서별 실제 수신 주기는 별도 실차 근거가 필요하다. [JS 디코더](../../dashboard/js/apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/js/JsTelemetryDecoder.java), [Telemetry](../../dashboard/js/apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/Telemetry.java) |
| DCT 온도 | 별도 클라이언트가 활성·점화·JS 조건에서 요청을 보내고 응답을 기다리며 종료·재시도 조건을 둔다. | 수동 수신 값과 구별하여 요청 발생, 응답·시간 초과·형식 오류·갱신 시각을 표기하는 별도 계약을 설계한다. 요청 실행은 첫 읽기·관찰 단계에 자동 포함하지 않는다. | 응답의 실제 차량 의미·온도 정확성은 소스만으로 확정할 수 없다. [DCT 클라이언트](../../dashboard/js/apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/js/JsDctClient.java) |
| 연비·주행 가능 거리 | 계기판 수신 처리와 별도의 실험적 연비 계산 코드가 있다. 계산 코드 자체가 검증된 연료 측정이 아니라고 표시한다. | 계기판 수신값과 추정 계산값을 별도 신호로 분리하고 원천과 계산 조건을 노출한다. | 해당 계산식의 JS 적용과 실제 값은 미확인이다. [JS 디코더](../../dashboard/js/apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/js/JsTelemetryDecoder.java), [Telemetry](../../dashboard/js/apps/dashboard/src/main/java/com/veloster/dashboard/vehicle/Telemetry.java) |

## 아직 해야 할 추적

위 표는 전체 Dashboard 신호의 완성 목록이 아니다. 각 신호의 소비 화면·그래프·진단값, 실제 코드의 분기 도달성, 기존 실차 자료 및 독립 API 적용 경로를 계속 조사한다. 특히 JS 디코더는 시작 부분에서 함수 `0x02`, `0x08`, `0x14`를 반환하므로 후반의 같은 값 처리 코드는 현재 그 조건에서 실행되지 않는다. 다른 수집 경로가 값을 제공하는지 따로 추적한다. 이 관찰은 코드 정적 점검이며 결함 확정이나 코드 변경이 아니다.

예상 통합 흐름과 UI 계약은 [API·점검 앱 기획](../11_plan/plan_2026-11-22_api_tester.md), 기존 프로토타입은 [데이터 경로](current_data_paths_2026-11-22.md)를 참고한다. Dashboard 소스는 참고용으로만 읽었고 이 작업에서 수정하지 않았다.

## 2026-11-25 JA-4 코어 반영과 적용 경계

Dashboard `Telemetry`는 수신 여부·현재 유효성·마지막 정상값의 시각·변경 시각을 별도로 다루고, 단위 이벤트가 기존 속도의 표본 시각과 횟수를 갱신하지 않게 한다. `JsTelemetryDecoder`와 `JsGearState`는 일부 상태에 대해 입력 시각 역행을 무시한다. 이 규칙 중 API 계약에 안전하게 일반화할 수 있는 부분을 js-api 코어의 `SignalDecoder`와 `VehicleDataCoordinator`에 반영했다. 유효한 숫자 0은 `AVAILABLE`, 미수신은 `NOT_RECEIVED`, decoder가 무효로 판정한 수신 표본은 `ERROR/INVALID_SAMPLE`로 나타낸다. raw 값·unit·수신 시각을 보존하고 단위 자동 변환은 하지 않는다. 같은 source의 과거 표본은 현재 값을 덮지 않으며 `NOT_RECEIVED`의 조회 시각은 비교 기준에서 제외한다.

Dashboard의 점화 gate는 앱이 관리하는 HSCAN 처리 정책이며 공통 코어의 모든 source에 동일하게 걸 수 있는 정책으로 옮기지 않았다. 2초·60초 만료 값은 화면 정책이며 API의 기본 freshness가 아니다. `JsGearState`의 selector/단수 코드는 클래스 주석처럼 PD DCT7 기반이다. `Telemetry.jsDctTemperatureReply`의 byte 위치/환산도 PD-2/OBDb 후보로 주석되어 있고 JS transport 확인이 없다. 두 해석 모두 JS 계약으로 추가하지 않았다.

`HUD/README.md`와 `HUD/android/src/studio/devorah/js/hudbridge/MainActivity.java`는 저장소가 사용자 작성 브리지 앱임을 밝힌다. 음악 widget 방송 수신과 선택적 cluster TBT 발신이 있으며 route input은 연결되지 않았고 실제 앞유리 HUD 출력은 미확인이다. 차량 텔레메트리 decoder/adapter나 JS API의 검증 근거는 찾지 못했다.

변경한 js-api 코어는 `SignalDecoder`, `SignalStateStore`, `VehicleDataCoordinator`이며 `VehicleApiCoreTest`에 0 vs 미수신, raw/unit 보존, invalid sample 및 오래된 callback 거부 검사를 추가했다. 첫 통합 실행에서 무표본 상태의 검사 시각을 실제 표본 시각으로 취급해 Fake DATC replay를 막는 회귀가 드러났다. no-sample 시각은 표본 순서 검사에서 제외하도록 수정했다. `python3 scripts/checks.py host --output ../build/results/vehicle-api-host-20261125-ja4-final-2.json` 결과 10 checks, 0 failed. 실제 차량·Android runtime 검증은 아니다.
