# 현행 HMD5 이미지 기준

작성: 2026-11-26. 이 문서는 js-api의 현재 펌웨어 근거 기준을 고정한다.

## 정본 이미지

| 항목 | 확인값 |
|---|---|
| HMD5 프로젝트가 가리키는 현재 OEM system 입력 | `/Users/horyeong/projects/car/hmd5gen-avd/research/avd_lab/oem-system/system.ext4` |
| 파일 크기 | 452,984,832 bytes |
| 재계산 SHA-256 | `b67e593dac04b4102a06d0f8eb2a5208724cf1a90243b7b150e55a0ca67dafda` |
| 정체성 근거 | HMD5 `research/avd_lab/boot-isolated.sh`의 기본 `SYSTEM_IMAGE` 경로가 이 파일을 가리키고, `research/avd_lab/RESTART.md`는 이 경로를 OEM source로 직접 지칭한다. JA-24가 이 경로 파일의 SHA-256을 다시 계산했다. README/FILE_INVENTORY 및 개별 run 복사본은 정본 경로 선정 근거로 사용하지 않는다. |

해시는 지정된 파일 자체에서 다시 계산했다. 이 정본은 HMD5 Gen5 AVD의 정적 분석용 OEM system 입력이다. 실차에 설치된 이미지와의 동일성, 실차의 현재 빌드, AVD의 실행 상태를 뜻하지 않는다. 개별 run 복사본이나 과거 로그의 근거를 이 파일의 증거와 합치지 않는다.

## 현행 근거와 미확인 경계

JA-23의 HMD5 정적 분석에서 확인한 범위는 순정 내비의 TBT 배열 처리 및 `NavigationCluster.updateTBTInfo` 호출, framework `IClusterService` 계약과 `ClusterService.NaviCluster` 계층, CarPlay/iAP2·DiPO 연결 및 미디어 소비 경로다. 분석 범위에서 구조화 RouteGuidance/maneuver callback은 식별되지 않았다. 호출 권한, 일반 앱 접근, 최종 전송 세부, 실제 계기판·HUD 표시와 해제는 별도 미확인이다.

이 문서와 JA-23에서 직접 다루지 않은 HSCAN/MICOM, 공조·DATC, 차체·BCM, N Custom, Provider, 진단 방송, Bluetooth widget, TAppService 및 socket 경로의 현재 HMD5 API·권한·입력·외부 호출 계약은 미확인이다. 해당 기능을 없다고 판정하지 않으며, 예전 이미지·앱 추출물·비교 빌드만으로 HMD5 계약을 추정하지 않는다.

JA-21의 Dashboard 자료는 사용자가 대상 차량 기록과 같다고 확인한 상태 관찰 자료다. 이는 HMD5 이미지에서 확인한 API/ABI나 호출 권한이 아니며, 일반 주행 모드 상태 관찰과 모드 변경 요청을 구분해 둔다.

## 보존 자료의 사용

과거 이미지·APK·ODEX·로그·덤프와 해시는 원래 위치와 출처 표기를 그대로 보존한다. 이들은 역사적 산출물과 출처 기록으로만 사용하며, 현재 HMD5 요구조건이나 ABI를 정하는 근거로 쓰지 않는다. V119/V141 이름에 따른 코드 분기, 선행 조건 또는 점검 생략을 두지 않는다. 현재 기준의 직접 확인이 없는 호출·권한·입력은 미확인으로 표시한다.

API 17 호스트/Fake 검사는 프로젝트의 컴파일·소비자 계약을 확인한다. HMD5 이미지 호환성이나 Android runtime·실차 동작을 증명하지 않는다. 이후 APK 빌드나 런타임 검증 결과는 해당 산출물과 시험 조건에 귀속해 기록한다.
