# js-api 작업 규칙

## 1. 프로젝트 목표와 역할 분담
- **최종 목표**: 벨로스터 JS(표준형 5세대, Android 4.2.2 / API 17 / Dalvik) 헤드유닛에서 `nemesis` 또는 `hmg-api`처럼 서드파티 앱이 사용할 수 있는 **최대한 많은 차량 API(조회, 리스너, 브로드캐스트 리시버, Binder, Provider, 소켓, 후킹 등)를 총망라한 통합 프레임워크**를 구축한다.
- **역할 분담**:
  - **프로젝트 관리 및 검수**: Antigravity (Paca 태스크/문서 관리, 방향성 및 코드 검수, 추가 지시)
  - **구현 및 펌웨어 조사**: `veloster-api-worker` (승인된 Paca `Todo` 수행, 코드/문서 수정, API 17 호스트 검증)
  - **실차 테스트**: `@codex` (MacBook 테스트 환경에서 사용자가 실행). 테스터는 구현 작업을 이어받지 않으며, 실제 차량 연결·ADB·설치는 사용자가 수행한다.

## 2. 작업 단위와 방식
- **현행 펌웨어 기준**: [현행 HMD5 이미지 명세](@memory/10_specification/current_hmd5_baseline_2026-11-26.md)에 지정된 이미지를 조사·구현·검증의 단일 기준으로 삼는다. 과거 버전 표기는 출처 이력으로 보존한다. 과거 버전 번호로 실행 경로를 분기하거나 점검을 생략하지 않는다.
- **도메인 단위 일괄 진행**: 단순 raw getter 1개씩 쪼개서 구현·문서화하는 루프를 금지한다. 도메인(예: 주행/HSCAN, MICOM/점화, 공조/DATC, 차체/BCM, N모드, 미디어/BT, Provider/Broadcast) 단위로 묶어 API 표면을 넓힌다.
- **통합 인터페이스 + Real/Fake 어댑터**: 모든 차량 신호/제어는 공통 `VehicleApi` 계약 아래에 두고, 실차용 `RealAdapter`와 호스트·앱 개발용 `FakeAdapter`(Mock/Replay)를 교체 가능하게 구현한다.
- **기존 자산 참조 허용**: `../dashboard/js`, `../HUD`, `../hmd5gen/research`(옛 `nav_5gen`: 펌웨어 원본·추출 이미지) 및 프로젝트 내 `@memory`의 검증된 신호·디코딩·실차 경험을 적극 참고하고 재사용한다.

## 3. 환경 간 테스트 인계
- worker와 `@codex` 테스터의 환경은 분리되어 있으므로 로컬 worktree, 임시 파일 또는 구두 설명만으로 소스·테스트 자료를 전달하지 않는다. 테스트에 필요한 변경은 작업 파일만 선별해 커밋하고 원격 저장소에 푸시한 뒤, 테스터가 해당 원격 브랜치를 fetch/pull 받는 Git 경로로 전달한다. 커밋·푸시는 이 프로젝트의 별도 승인 경계를 따른다.
- 인계에는 원격/브랜치와 테스트 기준 commit SHA를 적는다. 테스터는 pull 후 `git rev-parse HEAD`로 기준 SHA와 일치하는지 확인하고, 결과 보고에도 실제 테스트한 SHA를 포함한다. APK를 전달하거나 설치하는 경우 APK 파일명, SHA-256, 서명/빌드 식별 정보도 함께 명시한다.
- **모든 테스트 요청에 실행 가능한 테스트 지시를 함께 전달한다.** 매번 다음을 구체적으로 적는다: 테스트 환경과 선행 조건, 이번에 확인할 항목, 각 항목의 실행 순서와 입력/조작, 기대되는 관찰 결과와 실패 분류, 회신할 증거(예: status-only 결과·안전한 오류 코드·로그 위치), 수행하지 말아야 할 동작과 안전 경계. 과거 결과나 일반적인 “테스트해 주세요”만 전달하지 않는다.
- 테스트 대상 APK나 정확한 commit SHA가 준비되지 않았으면 어떤 빌드/소스를 기준으로 테스트할지 분명히 알 수 있도록 인계를 보류하고, 준비되지 않은 상태를 기록한다. 테스트 결과는 호스트 검사, APK 빌드/서명, 설치, Android runtime, 실차 동작을 구분해 보고한다.

## 4. 파일 및 자산 관리
- **APK 인계**: 사용자가 빌드와 푸시를 요청하면 검증한 AOSP 서명 Tester·Consumer APK를 `handoff/`에 날짜와 시각이 포함된 이름으로 저장하고 소스 변경과 함께 커밋·푸시한다. 서명 키와 중간 빌드 파일은 로컬에 둔다.
- **`/private/tmp` 사용 금지**: 추출한 ODEX, APK, 디컴파일 결과물, 테스트 산출물은 절대 `/private/tmp`에 두지 않고 `js-api/assets/` 등 프로젝트 디렉터리 내부에 보관한다.
- **`@memory` 기록**: 주요 조사 결과, 실차/빌드 판별, API 동작 요약은 프로젝트 내 `@memory/`에 누적 기록해 세션 간 맥락이 유실되지 않게 한다.
- **문서 동기화**: 작업 전후 Paca(`js-api`, prefix `JA`)의 태스크를 확인하고 진행 상황·결과·변경 파일·막힌 지점을 코멘트로 남긴다.

## 5. 차량 검증 및 ADB 경계
- 실차 테스트는 현재 **비root ADB**로 진행하며, 실제 차량 연결·실행은 사용자가 수행한다. 에이전트는 임의로 ADB를 실행해 차량 상태를 변경하지 않는다.
- 사용자가 테스트를 실행할 수 있도록 통합 테스트 앱(`hscan-tester` 확장 등)과 명확한 실행/덤프 수집 절차를 제공한다.
- 분석·컴파일·Fake 호스트 테스트·실차 ADB 검증 결과는 문서와 코드에서 명확히 구분해 표기한다.

## 6. 앱 개발자 문서

- 앱이 소비하는 API를 추가하거나 변경할 때 [앱 연동 가이드](docs/vehicle_plugin_integration.md), [API 레퍼런스](docs/vehicle_plugin_reference.md), [테스터 디버깅 가이드](docs/vehicle_plugin_debugging.md) 중 영향을 받는 문서를 코드와 함께 갱신한다. README에서 각 문서로 들어갈 수 있게 한다.
- API 레퍼런스는 Android Developers 형식을 참고한다. 타입별로 용도와 메서드를 찾을 수 있게 하고, 인수·반환값·예외, `null`과 상태 의미, 호출 시점과 스레드 조건을 실제 구현에 맞춰 설명한다. 가이드는 사용 순서와 예제를 중심으로 쓴다.
- 문서를 갱신한 뒤 전문을 읽고 시그니처, 파일 예시, 화면 이름과 링크를 코드와 대조한다. 지원하는 계약과 호스트·Android 런타임·실차에서 확인한 범위를 각각 표시한다.

## 7. 저장소 구조와 `@memory`

- **소스는 표준 Android 모듈 레이아웃**을 따른다. `library/`(`vehicle-api-core`, `vehicle-api-integration`), `apps/`(`hscan-tester`, `hscan-tester-consumer`), `probes/`(HSCAN·MICOM·Provider 등 조사용 모듈)로 나누고, 각 모듈은 `src/main/java`, 시험이 있으면 `src/test`, 필요하면 `src/compileOnly`를 쓰고, APK를 만드는 모듈만 `src/main/AndroidManifest.xml`을 둔다. `settings.gradle`이 모듈 목록을 선언한다. 실제 API 17·Java 7 빌드와 호스트 검사는 `scripts/checks.py`와 모듈별 `check.sh`/`build.sh`가 수행한다.
- **저장소에는 코드, `docs/`의 앱 개발자 문서 3종, README, 이 규칙만 둔다.** 목표·명세(`10_specification`)·계획(`11_plan`)·근거(`12_logic`)·차량 연구와 원시 실측 자료(`13_research`)·조사 보고서와 로그(`20_documents`)·초안(`01_inbox`)·`todo.md`는 `@memory/`에 둔다. `@memory`는 Google Drive `veloster/veloster-js-api`로 연결한 심볼릭 링크이며 Git에서 제외한다. 새 조사·계획·할 일 기록은 `@memory/`에 쓴다.
- 앱 개발자 문서의 위치는 `docs/`이다. 위 §6의 문서 갱신 규칙은 그대로 적용한다.
