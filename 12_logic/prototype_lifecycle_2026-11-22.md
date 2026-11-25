# 기존 프로토타입의 호출과 수명

2026년 11월 22일 기준 소스와 각 모듈 설명을 정리했다. 서로 다른 프로토타입의 인터페이스를 공통 API가 이미 제공하는 것으로 해석하지 않는다. 실제 장치 결과는 확인되지 않았다. 전체 기능 경로는 [현재 데이터 경로](current_data_paths_2026-11-22.md)에 있다.

| 모듈 | 현재 호출·수명 | 결과와 주의점 |
|---|---|---|
| HSCAN 조회 | [클라이언트](../prototype/hscan-read/src/main/java/org/jsapi/hscan/HscanReadClient.java)의 `read` 호출 시 reflection으로 연결해 조회한다. | 속도·주행거리와 호출 시각을 묶지만 원자적 차량 측정이 아니다. 이름이 단위나 실차 정확성을 입증하지 않는다. |
| MICOM | [클라이언트](../prototype/micom-read/src/main/java/org/jsapi/micom/MicomReadClient.java) 생성 시 서비스 확인, `start`에서 리스너 등록, `close`에서 정리한다. 닫힌 뒤 대기 중인 callback은 무시한다. | 조회의 `available`은 음수 제외 기준이다. 비교 OEM 구현은 등록 오류를 삼킬 수 있어 `start` 반환이 등록 성공을 보장하지 않는다. [등록과 초기값](../prototype/micom-read/README.md) |
| Provider 조회 | [조회기](../prototype/provider-read/src/main/java/org/jsapi/provider/ProviderReader.java)는 허용 주소만 사용하고 source에 query를 요청한다. Android 연결부가 cursor를 제공하며 처리 후 닫는다. | 결과에 성공·빈 결과·null cursor·거부·오류 등을 구분한다. 행·열 제한은 provider 내부 작업량 제한이 아니다. 실제 query와 초기화 영향은 미확인. |
| Provider 관찰 | [관찰기](../prototype/provider-observe/src/main/java/org/jsapi/provider/observe/ProviderObserver.java)가 명시적으로 등록하고 구독 객체를 닫을 때 해제한다. | callback은 변경 통지를 전달한다. 자동으로 새 값을 조회하지 않는다. 실제 통지와 하위 주소 처리는 실차 미검증. |
| HSCAN 소켓 | [소켓 리더](../prototype/hscan-mux-read/README.md)는 명시적 연결 후 바이트를 읽는다. | 쓰기 API나 프레임 해석을 제공하지 않는다. 실제 연결·수신과 읽기 대기 종료 조건을 통합 시 별도로 검증해야 한다. |
| 방송 | [방송 리더](../prototype/hscan-diagnostic-broadcast/README.md)는 명시적 등록·해제를 사용한다. | 이벤트 형식과 발신 신뢰를 분리한다. 차량 진단 요청을 실행하지 않는다. |
| N 모드 | [입력 해석기](../prototype/nmode-performance/README.md)는 호출자가 준 배열만 해석한다. | 수집·이전값 보관 기능이 없다. 토크 기준값 갱신 여부를 별도로 확인한다. |
| 차량 서비스 | [Binder 리더](../prototype/tappservice-read/README.md)는 호출자가 바인딩과 조회를 실행한다. | 작성된 조회만 제공하며 바인딩·접근·실차 값은 미확인. |

향후 중앙 서비스의 재시작, 최초 스냅샷과 구독 경계, 다중 소비자와 수집원 공유는 위 모듈에 구현된 기능이 아니다. [기획의 API 계약](../11_plan/plan_2026-11-22_api_tester.md#api-계약-제안)에서 제안과 검증 기준을 구분한다.

Dashboard의 수집 수명·보관 정책과 비교할 항목은 [값 활용 참고 장부](dashboard_value_reference_2026-11-22.md)에 기록한다. 향후 어댑터 연결 시 동일성은 기능별로 확인한다.
