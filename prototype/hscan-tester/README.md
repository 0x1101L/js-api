# 통합 Vehicle API Tester

이 API 17 점검 APK는 공통 `VehicleApi`를 통해 12개 source 상태와 신호 상태를 수집합니다. source ID는 `hscan-read`, `micom-read`, `provider-read`, `provider-observe`, `hscan-diagnostic-broadcast`, `tappservice-read`, `hscan-mux-read`, `nmode-performance`, `climate-datc`, `body-bcm`, `nmode-app-surface`, `media-bluetooth`입니다.

## 서비스와 consumer 데모

테스터 APK는 `org.jsapi.tester/org.jsapi.tester.TesterApiService`를 exported bound service로 제공합니다. 서비스는 `org.jsapi.tester.permission.BIND_VEHICLE_API` signature 권한으로 보호됩니다. 별도 `org.jsapi.tester.consumer` APK는 명시적 컴포넌트 바인딩으로 서비스에 연결해 source 상태와 `hscan.speed` 상태를 표시합니다.

Climate와 N-mode 진단 source는 JS V119 앱 manifest의 서비스 컴포넌트에 명시 바인딩을 시도하고, Body source는 확인된 `onDoorStateChanged(int,int):void` callback 서명을 검사합니다. 연결이나 서명 확인이 차량값 조회·listener 전달을 뜻하지는 않습니다. 현재 JS 근거에는 독립 앱에서 사용할 getter 또는 callback 등록 계약이 없으므로, 외부 Binder 계약이 확인되지 않으면 `SERVICE_UNAVAILABLE`, `PERMISSION_DENIED`, `API_MISMATCH` 또는 `ACCESS_PATH_UNVERIFIED` 상태로 보고합니다. 시험 앱은 N-mode의 앱 내부 단일 listener를 교체하거나 차량 제어 메서드를 호출하지 않습니다.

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

비root ADB 사전 점검과 결과 수집 명령은 프로젝트 루트 [README](../../README.md)의 **통합 SDK와 차량 점검** 절차를 따릅니다. 호스트 컴파일·Fake 검사와 APK 서명 확인은 Android Binder 실행이나 차량 권한·신호를 검증하지 않습니다. 실제 기기 설치, 앱 간 Binder 동작, 차량에서의 source 결과는 아직 미검증입니다.
