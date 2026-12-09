# 차량 provider 읽기 프로토타입

> **HMD5 기준 (2026-11-26):** URI allowlist는 과거 provider 조사에서 기록한 후보 목록이다. 현재 HMD5 이미지에서 authority·권한·query schema·반환 의미는 확인되지 않았다. allowlist 통과나 host Fake는 접근 권한·차량값을 보장하지 않는다. [현행 기준 명세](../../@memory/10_specification/current_hmd5_baseline_2026-11-26.md)

Android 4.2.2/API 17에서 차량 설정·진단 provider를 조회할 수 있는지 나중에 검증하기 위한 라이브러리다. 생성 시에는 아무 작업도 하지 않는다. 앱이 `ProviderReader.query`를 명시적으로 호출해야만 `ContentResolver.query`가 실행된다. 이 디렉터리에는 실행 앱, 자동 실행 서비스, 브로드캐스트 수신기나 기기 연결 기능이 없다.

JS provider DEX의 문자열에서 발견하고 manifest의 `exported="true"` provider authority와 맞는 26개 URI와 별도 matcher로 확인한 주행 부가정보 1개와 Valet 통계 1개를 포함해 28개 후보를 허용한다. 같은 DEX에 있더라도 외부 공개가 확인되지 않은 내부 DB 주소 4개는 허용 목록에서 제외했다. 쿼리 문자열, 경로 추가, 대소문자 변경도 허용하지 않는다. 허용은 provider가 해당 경로를 실제 매칭하거나 조회를 허용한다는 뜻이 아니다. Android 연결부에서도 같은 제한을 검사하며 쓰기 API는 제공하지 않는다. 기존 26개 후보와 manifest permission 표는 [URI 증거표](../../evidence/provider_uri_candidates_2026-11-21.tsv)에 있고, 추가 후보는 아래에 연결했다.

호출자는 Android의 `ContentResolver`를 전달해 `AndroidProviderSource`와 `ProviderReader`를 만들고, 조사 대상이 된 후보를 직접 지정해 `query`를 호출한다. 결과는 성공, 빈 결과, null cursor, 권한 거부, 허용되지 않은 URI, 기타 오류를 구분한다. `Result.cause`는 조회·행 읽기 예외를 보존하고, cursor 종료 예외는 `closeFailure`에 별도로 남긴다. 종료만 실패한 경우 두 필드는 같은 예외를 가리킨다. 커서를 닫으며 최대 50행과 64개 컬럼을 반환한다. 51번째 행이 있으면 결과를 50행으로 제한하고 `truncated`를 표시한다. 열 이름 중복, 64개 초과, 커서 종료 오류는 오류로 처리한다. null은 보존하고 이진 값은 `[binary]`로 표시한다. 결과 값은 개인정보나 차량 식별 정보를 포함할 수 있으므로 자동으로 출력하거나 저장하지 않는다.

조회와 [변경 감시](../provider-observe/README.md)를 함께 사용하는 앱은 API 17 JAR을 생성할 수 있다. 출력 경로의 상위 폴더가 있어야 하며 기존 파일은 덮어쓰지 않는다.

```sh
sh probes/provider-read/build.sh /path/to/app/libs/js-provider.jar
```

JAR은 두 모듈의 공개 클래스와 Android 연결부를 담는다. 조회와 감시는 각각 명시적으로 호출해야 하며 감시 통지가 값을 자동으로 조회하지 않는다. 검사에서는 패키징된 JAR로 API 17 소비 코드를 컴파일하고 가짜 resolver를 사용해 조회 및 관찰 연결부를 실행한다. Android SDK 클래스는 JAR에 포함하지 않는다.

행 제한은 반환 결과의 크기를 제한할 뿐 provider 쪽의 작업량이나 지연 시간을 제한하지 않는다. 호출자는 주 스레드 차단을 피하도록 실행 위치를 정해야 한다. provider가 쿼리만으로 내부적으로 어떤 일을 하는지는 이 프로토타입만으로 알 수 없다.

호출 예시는 다음과 같다. 실행 시점은 앱 개발자가 사용자의 명시적 동작에 연결해야 한다.

```java
ProviderReader reader = new ProviderReader(new AndroidProviderSource(resolver));
// 사용자가 조회를 명시적으로 요청한 경우에만 호출한다.
ProviderReader.Result result = reader.query(ProviderReader.VEHICLE_INFO);
```

## 호스트에서 확인

프로젝트 루트에서 다음을 실행한다.

```sh
probes/provider-read/check.sh
```

스크립트는 기본적으로 같은 작업 공간의 Android API 17 `android.jar`와 JDK 17을 사용하며, `ANDROID_17_JAR`와 `JAVA_17_HOME`으로 경로를 바꿀 수 있다. Android SDK를 기준으로 Java 7 바이트코드 컴파일을 확인하고, 별도로 순수 Java 가짜 source를 사용해 조회 로직을 시험한다. 임시 빌드 결과는 검사 종료 시 삭제한다.

Android SDK의 `android.jar`는 컴파일용이다. Android 연결부 검사는 가짜 `ContentResolver`를 사용하는 호스트 JVM에서 실행한다. 이 검사는 APK 빌드·설치, Dalvik 실행, 실제 provider 접근, 권한 부여, 데이터의 정확성이나 차량 동작을 증명하지 않는다. 실제 provider 호출은 사용자가 명시적으로 실행하는 별도 앱 또는 도구가 준비되어야 한다. 이 프로토타입은 그 실행 진입점을 제공하지 않는다.

기존 상세 보고서에 있던 [주행 부가정보 조회 후보](../../evidence/js_driving_info_provider_2026-11-22.md)를 2026-11-22에 허용 목록에 추가했다. 실제 접근·데이터는 미확인이다.

주행 부가정보의 초기화가 쓰기 가능한 DB를 여는지는 보존된 비교 framework를 이용해 조건부로 복원한 과거 후보이다. provider 초기화 시 DB 생성이나 업그레이드가 일어날 가능성이 있으며 현재 HMD5 입력의 호출·권한·입력 및 실차 동작은 확인되지 않았다. [근거](../../evidence/js_driving_info_provider_2026-11-22.md#감시-누락과-저장소-초기화-조건--후속-조사-51)

## Valet 통계 조회 후보

`ProviderReader.VALET_STATS`를 명시적으로 조회하면 활성 상태·시각·주행·공회전·거리·최고속도에 해당하는 9개 열만 provider에 요청한다. 비밀번호와 불일치 횟수 등은 요청하지 않는다. 반환된 열의 이름과 순서가 요청한 목록과 다르면 행 값을 읽기 전에 오류로 처리하고 cursor를 닫는다. 이는 앱 측 처리이며 provider가 projection을 무시하는 경우 provider 내부 처리나 프로세스 간 전송까지 통제한다는 뜻은 아니다.

API 17 컴파일, 순수 Java 대역 검사 57개 및 Android 어댑터의 대역 resolver 전달 검사를 통과했다. 대역 resolver는 Android 런타임이 아니며 실제 권한·기기 provider의 열 반환·DB 초기화 영향은 확인되지 않았다. [조회 후보와 계산 조건](../../evidence/js_valetmode_provider_2026-11-22.md)
