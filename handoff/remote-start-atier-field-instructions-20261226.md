# 원격시동 A등급 읽기 전용 실차 테스트 — 실행 지시 (2026-12-26)

- 대상 APK: `handoff/js-api-remote-start-atier-tester-20261226-145440.apk`
- 패키지: `org.jsapi.tester` (versionCode 2, versionName 1.1)
- 서명: 일반(비 AOSP 플랫폼) 서명. 이전에 설치된 적이 있는 같은 패키지명 APK(AOSP 플랫폼
  서명본 등)가 있으면 서명이 달라 업데이트 설치가 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`로
  거부된다.

## 0. 선행조건

- 비root ADB로만 진행한다. root 승격 시도 없음.
- 차량은 주차 상태. 전원 상태(ACC OFF 또는 ON)를 기록해 둔다.
- 주행 중 어떤 단계도 실행하지 않는다.

## 1. 기존 설치 제거(필수, 서명 달라 충돌함)

```sh
adb uninstall org.jsapi.tester
```
(설치된 적이 없으면 "Failure [DELETE_FAILED_INTERNAL_ERROR]" 류 메시지가 떠도 무시하고 다음 단계로 진행)

## 2. 서비스 존재 확인(읽기 전용, 앱 설치 전에 먼저)

```sh
adb shell service list
```
`com.hkmc.micom.bcm`, `com.hkmc.micom.tmu`, `com.hkmc.micom.power` 세 서비스가 보이는지만 확인한다.
상태 변화를 일으키지 않는 조회이다.

## 3. 앱 설치

```sh
adb install handoff/js-api-remote-start-atier-tester-20261226-145440.apk
```

## 4. A등급 읽기 전용 진단 실행 (필수, 1회만)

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

## 5. (선택, 사용자 승인 시만) B등급 리스너 등록/해제 1회

1. "B등급 리스너 등록/해제" 버튼을 1회만 누른다.
2. 등록 후 약 10초 대기 — 콜백이 왔는지 여부만 확인한다(메서드 이름은 모름, 원시
   `callback_txn_N`으로만 기록됨).
3. 화면을 강제로 나가거나 앱을 강제 종료하지 않는다 — 10초 후 앱이 자동으로 리스너를
   해제한다.

## 6. 회신할 증거 (status-only)

- 화면에 뜬 각 줄(서비스/메서드/txn/분류/값 또는 예외 클래스명) 그대로 캡처, 또는 앱의
  "결과 JSON 저장" 버튼으로 저장한 파일.
- 포함하지 않는 것: VIN, GPS, 전화번호, 주소, 전체 로그 원문, 키/토큰(앱이 애초에
  기록하지 않음).
- 함께 적을 것: 실제 테스트한 commit SHA(`git rev-parse HEAD`), 전원 상태(ACC OFF/ON),
  테스트 시각.

## 7. 하지 말아야 할 동작 / 안전 경계

- D등급(엔진 시동/전원/리셋 계열) 호출 없음 —애초에 이 APK 코드 어디에도 번호가 없다.
- 같은 세션에서 A등급/B등급 버튼을 반복 연타하지 않는다(각 1회).
- 리스너를 등록한 채로 화면을 벗어나거나 앱을 강제 종료하지 않는다.
- 주행 중 실행 금지.
- **차량 상태 변화가 보이면(경고음, 점등, 화면 변화 등) 즉시 중단**하고 `UNEXPECTED_STATE_CHANGE`로
  기록해 보고한다. 추가 버튼을 누르지 않는다.
- root 승격 시도 없음. 비root ADB만 사용한다.
