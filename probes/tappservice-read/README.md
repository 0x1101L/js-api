# TAppService 읽기 전용 Binder 프로토타입

> **HMD5 기준 (2026-11-26):** service 및 getter 후보는 과거 앱 snapshot 분석에서 유래했다. 현재 HMD5 이미지의 Binder ABI·permission·입력 및 일반 앱 접근은 확인되지 않았다. [현행 기준 명세](../../@memory/10_specification/current_hmd5_baseline_2026-11-26.md)

JS 앱 스냅샷에서 확인한 텔레매틱스 Binder의 상태 조회 후보를 API 17에서 연결하는 최소 모듈이다. 바인딩과 각 조회는 호출자가 직접 실행해야 한다. 생성이나 연결만으로 값을 읽지 않으며, 이 모듈은 조회 두 개만 제공하고 서비스 요청·설정 변경 메서드는 포함하지 않는다.

확인한 후보는 서비스 내부 상태 정수와 마지막 GPS 상세 시각 문자열이다. 상태 정수의 코드표, GPS 값의 최신성, 일반 앱에서 Binder 호출이 통과하는지는 실차에서 확인하지 않았다. Binder 메서드 본문에는 명시적인 Binder caller permission 검사 호출이 보이지 않았지만, 서비스의 실행 환경과 내부 종속 기능이 접근을 제한할 수 있다.

프로젝트 루트에서 다음 명령으로 API 17 SDK 컴파일을 확인한다.

```sh
probes/tappservice-read/check.sh
```

이 검사는 API 17 SDK로 컴파일하고 fake `Context`로 application context가 null인 경우의 fallback, bind/close 동시 호출, 이전 unbind 완료 전 재바인딩, unbind 실패 후 `close()` 재시도, 종료 후 늦게 전달된 callback 처리를 호스트 JVM에서 확인한다. 실제 서비스 바인딩, Binder 값 반환, 권한, 차량 동작은 검증하지 않는다. 쓰기·원격 제어 기능은 이 모듈에 넣지 않는다.
