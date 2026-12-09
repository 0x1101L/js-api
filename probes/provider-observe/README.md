# Provider 변경 감시 프로토타입

> **HMD5 기준 (2026-11-26):** 후보 URI와 observer 생산 경로는 과거 provider 분석에서 유래했다. 현재 HMD5 이미지에서 authority·권한·notify 생산 및 외부 전달은 확인되지 않았으며 HMD5 계약으로 간주하지 않는다. [현행 기준 명세](../../@memory/10_specification/current_hmd5_baseline_2026-11-26.md)

Android 4.2.2/API 17의 `ContentObserver`로 provider URI 변경 통지를 받을 수 있는지 시험할 연결 모듈이다. 생성만으로는 observer를 등록하지 않는다. 호출자가 허용 URI 하나를 명시해 등록해야 하고, 닫을 때 등록을 해제한다. 변경 callback만 전달하며 자동 조회·로그·파일 저장은 하지 않는다. callback에서 값이 필요할 때 기존 읽기 전용 [provider 클라이언트](../provider-read/README.md)를 별도로 호출한다.

후보 URI는 [근거표](../../evidence/provider_uri_candidates_2026-11-21.tsv)의 26개와 별도 matcher로 확인한 주행 부가정보와 Valet 통계를 각각 1개씩 포함해 28개로 제한한다. 허용 목록은 provider가 URI를 처리하거나 권한을 허용한다는 뜻이 아니다.

소비 앱용 JAR은 조회 API와 함께 생성한다. 생성 방법과 패키징 검사 범위는 [provider 읽기 모듈](../provider-read/README.md)에 있다. 호출자는 반환받은 `Subscription`을 보관하고 감시가 끝날 때 `close()`를 호출한다. 통지는 별도 조회를 수행하라는 신호로 사용할 수 있지만 값 자체를 포함하지 않는다.

JS provider의 읽기 ODEX를 API 17 Dalvik opcode를 보존해 확인했을 때 공개 후보 provider들의 `query`는 결과 cursor에 조회 URI를 `setNotificationUri`로 설정한다. 이는 Android 변경 감시를 붙일 직접적인 근거다. 이 호출만으로 provider가 실제 변경 때 통지를 발행하는지, 변경이 실시간 차량 상태를 반영하는지는 확정되지 않는다. 이 프로토타입은 그 통지를 실제 장치에서 수신했는지 증명하지 않는다.

## 호스트에서 확인

프로젝트 루트에서 다음을 실행한다.

```sh
sh probes/provider-observe/check.sh
```

검사는 API 17 SDK로 Java 7 컴파일을 확인하고, 가짜 source로 생성 시 무등록, 허용 목록, callback 전달과 중복 해제를 시험한다. SDK `android.jar`는 컴파일만 확인하므로 실제 `ContentObserver` 등록과 차량 통지는 별도 런타임 검증 대상이다.

기존 상세 보고서에 있던 [주행 부가정보 조회 후보](../../evidence/js_driving_info_provider_2026-11-22.md)를 2026-11-22에 허용 목록에 추가했다. 실제 접근·통지는 미확인이다.

주행 부가정보와 Valet 통계 주소는 행별 하위 주소 알림도 받도록 등록한다. 나머지 후보는 해당 주소만 관찰한다. 이 설정은 비교 프레임워크를 이용한 조건부 복원에 근거하며 실제 Android 등록과 알림 수신은 미확인이다. [근거](../../evidence/js_driving_info_provider_2026-11-22.md#감시-누락과-저장소-초기화-조건--후속-조사-51)

Valet 주소는 읽기 목록과 공유해 감시 대상에도 포함된다. 하위 주소의 실제 알림 전달 및 실차 통지는 확인하지 않았다.

Valet 통계 주소는 행별 insert가 하위 URI로 통지될 수 있어 descendants 등록을 사용한다. base URI의 update/delete 통지도 포함하도록 설계했다. 보존된 Provider ODEX의 quickened 호출 target과 현재 HMD5의 알림 생산 경로는 확인되지 않았으므로 이 통지 해석은 과거 정적 후보로 남는다. [근거](../../evidence/js_valetmode_provider_2026-11-22.md#변경-알림과-valet-uri-감시--후속-조사-55)
