# 통합 Vehicle API Tester

이 API 17 점검 APK는 공통 `VehicleApi`를 통해 12개 source 상태와 신호 상태를 수집합니다. source ID는 `hscan-read`, `micom-read`, `provider-read`, `provider-observe`, `hscan-diagnostic-broadcast`, `tappservice-read`, `hscan-mux-read`, `nmode-performance`, `climate-datc`, `body-bcm`, `nmode-app-surface`, `media-bluetooth`입니다.

## 서비스와 consumer 데모

테스터 APK는 `org.jsapi.tester/org.jsapi.tester.TesterApiService`를 exported bound service로 제공합니다. 서비스는 `org.jsapi.tester.permission.BIND_VEHICLE_API` signature 권한으로 보호됩니다. 별도 `org.jsapi.tester.consumer` APK는 명시적 컴포넌트 바인딩으로 서비스에 연결해 source 상태와 `hscan.speed` 상태를 표시합니다.

Climate와 N-mode 진단 source는 과거 앱 분석에서 얻은 서비스 컴포넌트 이름 후보에 명시 바인딩을 시도하고, Body source는 보존된 door callback 서명 후보를 검사합니다. 이 구성요소가 HMD5 이미지에 있는지와 권한·외부 API 계약은 확인되지 않았습니다. 연결이나 서명 확인은 차량값 조회·listener 전달을 뜻하지 않습니다. 외부 Binder 계약이 확인되지 않으면 `SERVICE_UNAVAILABLE`, `PERMISSION_DENIED`, `API_MISMATCH` 또는 `ACCESS_PATH_UNVERIFIED` 상태로 보고합니다. 시험 앱은 N-mode의 앱 내부 단일 listener를 교체하거나 차량 제어 메서드를 호출하지 않습니다.

BTAudio widget 이벤트의 `audio_current_time`과 `audio_total_time`은 nullable `Long`, `invisible`은 nullable `Boolean`으로 보존합니다. 나머지 widget extra도 선택 항목으로 처리합니다.

프로젝트 루트에서 SDK JAR과 APK 두 개를 빌드합니다. Tester 빌드의 두 번째 인자를 생략하면 consumer APK가 tester APK 옆에 생성됩니다. 각 빌드는 새 임시 테스트 키를 만들기 때문에 Binder 데모에는 같은 빌드에서 만든 APK 쌍을 사용해야 합니다.

```sh
sh prototype/vehicle-api-integration/build-sdk.sh build/artifacts/js-api-sdk-api17.jar
sh prototype/hscan-tester/build.sh build/artifacts/js-api-vehicle-tester-YYYYMMDD.apk
adb -s YOUR_SERIAL install build/artifacts/js-api-vehicle-tester-YYYYMMDD.apk
adb -s YOUR_SERIAL install build/artifacts/js-api-vehicle-tester-YYYYMMDD-consumer.apk
```

두 앱을 설치한 뒤 consumer 데모를 열고 연결 버튼을 누릅니다. 데모는 신호 값을 표시하지 않으며, 연결 또는 조회 성공도 실차 데이터의 의미와 최신성을 확인하지 않습니다.

## Tester 진단과 검증 상태

테스터에서 **전체 차량 API 경로 진단 및 JSON 저장**을 누르면 조회와 listener 등록을 시작하고, 최대 2.5초 동안 비동기 응답을 모아 private `files/`에 JSON을 저장합니다. **현재 상태 JSON 다시 저장**은 이후 도착한 상태를 새 파일에 기록합니다. 덤프에는 source·신호 상태, 수신 시각, 오류 코드, 단위와 값 유형만 포함됩니다. 실제 신호 값, Provider 행, Binder 문자열과 raw socket payload는 저장하지 않습니다.

## 선택형 첫 실차 시험

이 절은 실험 경로의 소스 동작 메모다. 현재 승인된 APK나 실차 실행 안내는 제공하지 않으며, 예전 sender/action 분석은 HMD5 이미지의 방송·권한 근거가 아니다. 현재 HMD5 런타임 결과로 취급하지 않는다.

**첫 실차 시험 · 누적거리 및 Bluetooth 오디오**는 status-only 진단과 분리된 opt-in 화면입니다. 시험은 최대 5분 동안 화면이 foreground인 동안만 관찰합니다. `hscan.odometer` 값은 화면에만 잠시 표시되며, 저장 결과에는 사용자의 비교 선택과 타입·단위·접근 상태만 남습니다.

Bluetooth evidence v2에는 `bluetooth_receiver_registration` (`registered` 또는 `registration_failed`), 전체 action 도착 수, 첫 120건의 순번·상대 초·재생 해석을 기록합니다. 이로써 receiver 등록 실패와 등록 성공 후 도착 0건을 구분합니다. 초기 v2 결과는 등록 상태를 기록하지 않았으므로 수집기가 그 값을 채워 넣지 않습니다. 상태 extra가 없거나 알 수 없는 형식인 action은 `unclassified`로 기록됩니다. 송신자는 미인증이며 sender identity, 임의 extra, 미디어 메타데이터와 raw payload를 저장하지 않습니다.

비root ADB 사전 점검과 결과 수집 명령은 프로젝트 루트 [README](../../README.md)의 **통합 SDK와 차량 점검** 절차를 따릅니다. 호스트 컴파일·Fake 검사와 APK 서명 확인은 Android Binder 실행이나 차량 권한·신호를 검증하지 않습니다. 실제 기기 설치, 앱 간 Binder 동작, 차량에서의 source 결과는 아직 미검증입니다.
