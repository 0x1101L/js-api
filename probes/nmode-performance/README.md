# N 모드 성능 입력 해석기

> **HMD5 기준 (2026-11-26):** decoder 입력 모양은 과거 앱 코드에서 유래한 후보이며 현재 HMD5 payload producer, 호출 경로, 권한, 단위는 확인되지 않았다. 배열 fixture 검사는 decoder 계약만 확인한다. [현행 기준 명세](../../@memory/10_specification/current_hmd5_baseline_2026-11-26.md)

JS V119 앱에서 확인한 출력·토크·부스트 콜백의 바이트 변환을 API 17용 순수 Java 해석기로 옮겼다. 호출자가 이미 받은 배열을 해석하는 모듈이며, 리스너 등록이나 차량 데이터 수신 기능은 아직 없다.

배열이 없거나 8바이트보다 짧으면 오류를 반환한다. 8바이트 이상이면 앞의 8바이트를 해석한다. 원본 앱은 특정 코드에서만 토크 기준값을 갱신하므로 `hasTorqueStandardUpdate`가 참인 경우에만 `torqueStandardUpdate`를 이번 입력의 갱신값으로 사용한다. 거짓일 때의 숫자 0은 새 토크값이 아니다. 이 모듈은 이전 값을 보관하지 않는다.

회전수라고 명명된 값과 나머지 필드는 **앱의 계산 입력 후보**다. 단위·차량 보정·최신성, 실제 표시 출력·토크·부스트와의 관계는 검증되지 않았다. 앱의 점화 조건이나 계산식을 재현하지 않으므로 점화가 꺼진 상태를 이 해석기만으로 판정할 수 없다. 순정 앱의 토크 계산은 G값 콜백에서 얻은 별도 입력도 사용한다. [연결 근거](../../evidence/js_nmode_gforce_link_2026-11-22.md).

## 확인

```sh
sh probes/nmode-performance/check.sh
```

API 17 SDK로 Java 7 컴파일을 확인하고, 호스트에서 짧은 입력, 0과 최댓값, 조건부 토크 기준값을 검사한다. 실제 OEM 리스너, Android 설치, Binder 접근 및 차량 값은 검사하지 않는다. 앱 코드의 근거는 [JS N 모드 파싱 조사](../../evidence/js_nmode_performance_parser_2026-11-22.md)와 [계산 및 표시 경로](../../evidence/js_nmode_display_2026-11-22.md)에 있다.
