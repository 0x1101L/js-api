# 통합 Vehicle API 코어

이 모듈은 개별 도메인 구현을 소비자 계약에서 분리한다. 앱은 `VehicleApi`를 사용하고, HSCAN·MICOM·Provider 등은 `VehicleDataSource`를 구현해 `RealVehicleAdapter`에 등록한다. 신호 이름이 중복되면 등록 순서가 우선 제공자를 정하므로 도메인 어댑터를 등록하는 조립 단계에서 순서를 명시해야 한다.

`SignalReading`은 해석값, 원시값, 단위, 출처, 수신 시각과 `SignalState`를 함께 보존한다. `SignalDecoder`는 도메인 디코더가 이미 해석한 표본의 유효 여부를 상태로 표현하고, 값·원시값·단위를 바꾸지 않는다. 표본이 없으면 `NOT_RECEIVED`, 실제 수신한 0은 해석된 0과 `AVAILABLE`로 구분한다. 수신했지만 도메인 검사에 실패한 표본은 `ERROR` / `INVALID_SAMPLE` 상태로 원시값과 단위를 보존한다. `SourceStatus`는 신호 값 상태와 별도로 각 데이터 출처의 연결·권한·오류 상태를 나타낸다. `SignalStateStore`는 같은 출처의 더 오래된 표본이 최신값을 덮지 않게 하고, 구독을 전달한다. 표본이 없다는 `NOT_RECEIVED` 상태의 조회 시각은 측정값 수신 시각으로 비교하지 않는다. 시각이 같은 표본은 허용하며, 서로 다른 출처의 시각은 비교하지 않는다. `VehicleDataCoordinator`는 공통 API의 조회·구독 경로에서 이 정책을 적용한다.

Dashboard에서 사용하는 신호별 만료 시간은 화면 갱신 정책이므로 코어 기본값으로 복사하지 않는다. 값 단위 변환은 각 도메인 source의 근거와 계약에 남긴다. PD DCT7 기어 코드와 DCT 응답/온도 매핑은 JS 동일 경로의 실차 근거가 확인되지 않아 이 코어에서 해석하지 않는다.

`FakeVehicleAdapter`는 명시적으로 구성한 시나리오 이벤트와 이미 해석된 덤프 표본을 주어진 순서대로 재생한다. 재생은 가상 시간을 기다리거나 차량 동작을 흉내 내지 않는다. 향후 JSON·바이트 덤프를 사용할 경우 별도 decoder가 `SignalReading`으로 변환한 뒤 넘겨야 한다.

현재 `RealVehicleAdapter`는 실제 HSCAN/MICOM/OEM 연결 코드가 아니라 도메인 `VehicleDataSource`를 등록·라우팅하는 조립 지점이다. `VehicleControlApi` 요청은 별도 계약이며, 명시적 opt-in이 없으면 거부하고 dry-run은 OEM 호출 없이 종료한다. 현행 HMD5 근거에서 제어 ABI가 확인되지 않은 실행 요청은 `UNSUPPORTED` / `API_MISMATCH`로 닫힌다. 따라서 이 구현은 실제 명령 전송이나 차량 제어 경로를 제공하지 않는다. 기존 프로토타입은 HMD5의 권한·입력·신호 계약이 확인되기 전까지 후보이며, 이 코어만으로 차량 연결·권한·신호 값을 보장하지 않는다.

## 검사

프로젝트 루트에서 `sh prototype/vehicle-api-core/check.sh`를 실행한다. 공개 API와 구현을 API 17 `android.jar`에 대해 Java 7 문법으로 컴파일하고, 호스트에서 Fake 시나리오·덤프 재생·구독·오류 상태를 검사한다. 검사 산출물은 `build/tmp/` 아래에서 실행 후 정리된다.
