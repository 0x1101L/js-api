# 원격시동 A등급 읽기 전용 + phone-status 실차 테스트 — 실행 지시 (2026-12-26)

- 최신 대상 APK: `handoff/js-api-remote-start-atier-tester-aosp-20261226-183811.apk`
  (versionCode 4, versionName 1.3). A·B·phone-status 전부 들어 있는 최신 빌드이며,
  B등급에서 **BCM 콜백을 메서드 이름 + 값으로 해독**한다(§4 참고).
  - SHA-256: `97478c1f3a1452972567ef08d5f1aa06e6a66cd264aa4451c2b4057c144cbf12`
  - consumer: `handoff/js-api-remote-start-atier-tester-aosp-20261226-183811-consumer.apk`
    (SHA-256 `f62b0bf086c4fec51f9ba3f9c508340a206a2f295b93e898db30178de20d9209`)
  - 빌드한 소스 커밋: `6cc7c9a041f0ec80743fe9a618a6729b0d737a8a`
- 이전 APK(참고용): `handoff/js-api-remote-start-atier-tester-aosp-20261226-145932.apk`
- 패키지: `org.jsapi.tester` (최신 versionCode 4, versionName 1.3)
- 서명: **AOSP 플랫폼 시험키**(공개, `build/signing-input/platform.pk8`/`platform.x509.pem`로 서명,
  서명자 인증서 SHA-256 `c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8`). 기존에
  설치된 `org.jsapi.tester`(이전 `handoff/js-api-hmd5-*-aosp-*.apk` 계열)와 **같은 서명**이라
  업데이트 설치 시 별도 uninstall 없이 `adb install -r`로 덮어쓸 수 있다.

## 해석 주의 — 반드시 읽을 것

이 APK는 **AOSP 플랫폼 서명**이다. 플랫폼 서명 앱은 일반 서드파티 앱보다 더 많은 시스템 권한을
가질 수 있다. 그래서 이번 A등급 호출이 전부 `OK`로 나와도, 그것이 증명하는 것은
**"플랫폼 서명 앱에서 해당 서비스에 접근 가능하다"**는 사실까지다. **"플랫폼 서명이 아닌 일반
서드파티 앱도 접근 가능하다"**는 것까지는 이번 테스트로 증명되지 않는다 — 그 비교(일반 서명
빌드와의 결과 대조)는 이번 라운드 범위 밖의 후속 옵션이다.

## 0. 선행조건

- 비root ADB로만 진행한다. root 승격 시도 없음.
- 차량은 주차 상태. 전원 상태(ACC OFF 또는 ON)를 기록해 둔다.
- 주행 중 어떤 단계도 실행하지 않는다.

## 1. 서비스 존재 확인(읽기 전용, 앱 설치 전에 먼저)

```sh
adb shell service list
```
`com.hkmc.micom.bcm`, `com.hkmc.micom.tmu`, `com.hkmc.micom.power` 세 서비스가 보이는지만 확인한다.
상태 변화를 일으키지 않는 조회이다.

## 2. 앱 설치

같은 서명이므로 기존 설치가 있어도 그대로 덮어쓴다(기존 설치가 없으면 `-r` 없이도 된다):

```sh
adb install -r handoff/js-api-remote-start-atier-tester-aosp-20261226-145932.apk
```

## 3. A등급 읽기 전용 진단 실행 (필수, 1회만)

1. 앱 실행 → "원격시동 A등급 읽기 전용 확인" 화면 진입.
2. "원격시동 A등급 읽기 진단 실행" 버튼을 **한 번만** 누른다.
3. 세 서비스(`bcm`/`tmu`/`power`)에 대해 `getService` 성공 여부와 descriptor 일치, 이어서
   A등급 화이트리스트 70개 호출의 결과가 화면에 순서대로 뜬다.

### 기대 관찰
- 세 서비스 모두 `getService` 성공, descriptor 일치.
- A등급 70개 전부 `OK`로 원시 값 반환.
- 차량 상태에 **어떤 변화도 없어야 한다**(소리·점등·화면 변화 없음).

### 실패 분류 (화면에 그대로 뜨는 값, 하나씩 해당)
`OK` / `SERVICE_NOT_FOUND` / `DESCRIPTOR_MISMATCH` / `SECURITY_EXCEPTION` /
`REMOTE_EXCEPTION_DEAD_OBJECT` / `CALLBACK_TIMEOUT` / `APP_EXCEPTION` / `CALL_TIMEOUT`
(이 앱이 쓰는 분류, A등급 동기 호출이 3초 넘으면 이 값)

## 4. (선택, 사용자 승인 시만) B등급 리스너 등록/해제 1회 — BCM 콜백 값 해독

> 이 단계는 아래 **최신 APK(versionCode 4 / 1.3)** 에서 바뀌었다. 이전
> `callback_txn_N` 방식 대신, BCM 콜백은 메서드 이름과 값으로 해독된다.

1. "B등급 리스너 등록/해제" 버튼을 1회만 누른다.
2. BCM 리스너가 등록되면, 앱이 **9개 void BCM 조회**(getParkBrakeStatus 등, 전부
   읽기 전용)를 0.3초 간격으로 한 번씩 호출한다. 이 조회들은 값을 void로 돌려주므로,
   값은 등록해 둔 BCM 리스너 콜백으로 비동기로 도착한다.
3. 등록 후 약 10초 대기한다. 이 동안 도착한 BCM 콜백은 메서드 이름 + 값으로 표시된다.
   예: `onDriveModeChanged(txn=17) ... value=[2]`, `onGearStatusInfoChanged(txn=19) ... value=[0,1]`.
   TMU·전원 리스너 콜백은 예전처럼 번호(`callback_txn_N`)로만 기록된다.
4. 화면을 강제로 나가거나 앱을 강제 종료하지 않는다 — 10초 후 앱이 자동으로 리스너를
   해제한다.
5. 회신 때 어떤 콜백이 어떤 값으로 떴는지 그대로 적어 준다. 특히 2개 조회
   (`getHornHazardBalramStatus`, `getHoodStatusInfo`)는 어느 콜백이 뜨는지 아직
   불명이라, 이 실행이 그 대응을 확정한다. 값(int)의 의미는 아직 미검증이니, 조작하면서
   값이 바뀌는지를 함께 보면 라벨을 붙일 수 있다(예: 기어를 P→R→N로 바꾸며
   `onGearStatusInfoChanged` 값 변화 관찰). 이 값들은 차량 상태 코드로, VIN·위치·전화번호·키가
   아니며 status-only 기록 범위 안이다.

## 5. phone-status 읽기 확인(읽기 전용, status-only)

이 화면은 맨 위의 최신 APK(`20261226-183811`, versionCode 4 / 1.3)에 이미 들어 있다.
그 APK 하나로 A·B·phone-status를 모두 실행할 수 있으니 별도 업데이트가 필요 없다.
(이전 `20261226-151018` versionCode 3 / 1.2 APK에도 이 화면이 있었다 —
SHA-256 `d043c75148443ed0e2c556966f077aae987281b73d8fff8435ff114c2093df1f`.)

순서:

1. A등급 결과 JSON을 먼저 저장한다. 진단이나 리스너 확인이 도는 중에는 설치하지 않는다.
2. `shasum -a 256`으로 파일을 확인하고 `adb install -r <APK>`로 설치한다.
3. 정차 상태에서 폰을 블루투스 핸즈프리로 연결한다. ACC만 켠 상태에서는 일부 차량 신호가 안 올 수 있으니 전원 상태를 적는다.
4. 앱 첫 화면 맨 아래의 **휴대전화·배터리·스위치 상태 확인 (읽기 전용)**을 누르고 10초 기다린다.
5. 폰 값(연결·배터리 단계·신호 단계·통신사)을 폰 화면과 비교한다. 배터리와 신호는 0~5단계이고 퍼센트가 아니다.
6. JS 배터리(충전량·전류·온도)는 시험값이다. 값이 나오는지와 상식적인 범위인지만 본다.
7. 정차한 채 좌우 방향지시등과 브레이크 페달을 사용자가 직접 한 번씩 조작해 표시가 따라오는지 본다. 주행거리는 계기판과 비교한다.
   회전 속도는 정차 중 약 +0.5가 나올 수 있다.
8. **상태만 JSON 저장**을 누르고, 화면에 나온 파일명으로 회수한다:

```sh
adb shell run-as org.jsapi.tester cat files/<파일명> | tr -d '\r' > <파일명>
```

항목별 분류: `정상 읽힘` / `비어 있음`(미수신·오래됨·권한 없음 등 화면 상태도 적음) / `틀린 값으로 보임`.
화면에는 통신사와 주행거리가 나오므로 화면 캡처는 회신하지 않는다. 화면을 열 때 앱은 순정 Bluetooth 앱에 현재 값을 묻는
방송 두 개를 보낸다. 차량 제어 요청은 없다.

## 6. 회신할 증거 (status-only)

- A/B등급: 화면에 뜬 각 줄(서비스/메서드/txn/분류/값 또는 예외 클래스명) 그대로 캡처, 또는
  앱의 "결과 JSON 저장" 버튼으로 저장한 파일.
- phone-status: 5번에서 저장한 JSON과, 각 항목이 "정상 읽힘/비어 있음/틀린 값으로 보임" 중
  무엇인지 한 줄씩.
- 포함하지 않는 것: VIN, GPS, 전화번호, 주소, 전체 로그 원문, 키/토큰(앱이 애초에
  기록하지 않음).
- 함께 적을 것: 실제 테스트한 commit SHA(`git rev-parse HEAD`), 전원 상태(ACC OFF/ON),
  테스트 시각.

## 7. 하지 말아야 할 동작 / 안전 경계

- D등급(엔진 시동/전원/리셋 계열) 호출 없음 — 애초에 이 APK 코드 어디에도 번호가 없다.
- 같은 세션에서 A등급/B등급 버튼을 반복 연타하지 않는다(각 1회).
- 리스너를 등록한 채로 화면을 벗어나거나 앱을 강제 종료하지 않는다.
- 주행 중 실행 금지.
- **차량 상태 변화가 보이면(경고음, 점등, 화면 변화 등) 즉시 중단**하고 `UNEXPECTED_STATE_CHANGE`로
  기록해 보고한다. 추가 버튼을 누르지 않는다.
- root 승격 시도 없음. 비root ADB만 사용한다.
