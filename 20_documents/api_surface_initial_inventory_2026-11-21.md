# JS 펌웨어에서 찾은 API 연결 후보

2026년 11월 21일 · 정적 조사 중간 결과

## 현재 판단

보유한 JS 업데이트 분기의 앱 스냅샷에는 차량 설정·주행 정보·진단 데이터, 공조, 블루투스 오디오와 시스템 서비스를 연결할 수 있는 조사 대상이 있다. 특히 차량 데이터 제공자와 일부 서비스는 외부 공개로 선언되어 있어 실제 접근을 확인할 구체적인 출발점이 된다. 다만 공개 선언은 데이터가 존재하거나 호출이 성공한다는 뜻은 아니다. 실차 실행 결과는 아직 없다.

기능을 우선해 공개 API, 서비스와 리스너, 브로드캐스트, provider, 속성·파일·소켓, stub, reflection, Dalvik 및 네이티브 후킹을 모두 후보로 둔다. 각 기능에서 읽기, 변화 관찰, 동작 호출, 수정이 각각 가능한지 따로 추적한다.

## HSCAN과 차량 통신에서 찾은 경로

JS 스냅샷의 차량 관리 앱 코드를 추가 확인했다. 이 앱은 HSCAN 어댑터를 통해 속도와 주행거리 조회, 상태 리스너 등록, 진단 요청 및 신호 설정 메서드를 호출한다. 해당 호출 명령을 ODEX 역어셈블리에서도 확인했다. 따라서 단순 문자열보다 구체적인 앱 측 연결 근거가 있다. 다만 HSCAN 어댑터 구현과 서비스, 권한, CAN 프레임과 실차 동작은 아직 확인하지 못했다.

차량 서비스 앱의 다른 HSCAN 코드에는 연비·주행 시간·연료 표시량 등 조회와 공조 요청이 등장한다. 리스너는 ABS·TCS·ESP 상태와, 다른 조건의 리스너에서 엔진 회전수·변속기 상태 등의 필드를 다룬다. 등록에는 국가와 제조사 조건이 있어 같은 코드가 JS 한국 차량에서 모두 실행된다고 볼 수 없다. `gear type`은 기어 종류를 뜻하는 이름이며 현재 단수로 해석하지 않는다. 값의 단위와 보정, 갱신 주기도 미확인이다.

또 다른 차량 통신 래퍼는 차체 제어·전원·공조·차량 정보 관리자와 리스너 타입을 참조한다. 차문, 기어 상태, 전원, 공조 등은 추적할 후보이지만, 코드 복원이 불완전해 JS에서의 등록·수신을 확정하지 않는다. MICOM 이미지에서도 CAN 및 진단 관련 문자열이 보인다. 현재는 문자열 수준의 단서이며 프레임 ID나 통신 계약을 알아낸 것은 아니다.

### 연결 계약과 권한: 이번에 더 확인한 내용

차량 관리 앱과 차량 서비스 앱은 모두 시스템 공유 UID를 선언하고 OEM 자동차 라이브러리를 사용한다. 두 앱은 자동차 상태·진단 등 OEM 권한도 요청하며, 차량 서비스 앱은 자동차 제어 권한도 요청한다. 이는 **해당 앱의 manifest 선언과 권한 요청 목록**이다. HSCAN 서비스가 정확히 어떤 권한을 검사하는지, 일반 앱에 권한이 부여되는지는 아직 알 수 없다.

차량 관리 앱의 ODEX 의존성 목록에는 자동차 프레임워크가 명시된다. 해당 앱 ODEX에서 클래스 목록을 확인했을 때 HSCAN 래퍼는 있지만 어댑터 클래스 정의는 찾지 못했다. 다른 라이브러리에 구현이 있을 가능성을 조사해야 하며, 의존성 이름만으로 그 안에 구현이 있다고 확정할 수 없다.

차량 서비스 앱의 래퍼는 서비스 컨텍스트로 기본 어댑터를 얻고, 로그 설정 리스너를 등록한다. 별도의 리스너 등록 코드에는 한국 지역 조건의 RSS 등록과, 다른 지역·제조사 조건의 상세 사고 정보 등록이 있다. 진단 상태 리스너 등록 메서드도 존재한다. 이 등록 코드가 대상 JS에서 실행되어 이벤트를 받는지, 누가 서비스를 등록하고 어떤 Binder를 제공하는지는 미확인이다.

차량 서비스 앱의 manifest에는 서비스 action이 있고, 복원된 `onBind`는 앱 내부 Binder 필드를 반환한다. 그러나 이 Binder가 HSCAN 어댑터 자체인지, 외부 앱에 차량 데이터를 제공하는지는 확인되지 않았다. 내부 서비스 인터페이스에 있는 메서드 선언도 같은 수준으로 취급한다.

추가로 JS 앱 manifest에서 `IviService`가 명시적으로 외부 공개되며 서비스 권한이 선언되지 않은 것을 확인했다. 후속 원 ODEX 확인에서는 이 서비스의 `onBind`가 일반 Binder를 반환하고 앱 호출용 transaction 메서드는 보이지 않았다. 텔레매틱스 `TAppService`는 Binder action과 27개 메서드를 가진 Stub을 제공한다. 해당 APK는 system shared UID이며 서비스 filter가 있어 API 17에서 외부 바인딩 후보지만, 실제 실차 접근은 미검증이다. provider query 본문 여러 곳에서 observer URI 설정을 확인했으며, 반환값과 변경 통지 발행은 별도 검증 대상이다.

텔레매틱스 서비스 ODEX에는 진단 완료 시 broadcast를 보내는 메서드가 있다. 그 방송은 정수 결과·진단 종류·알림 번호를 전달하며, 이 송신 호출에는 receiver permission 인자가 없다. 이는 진단 완료 통지를 관찰할 후보이지 실시간 차량 상태 API는 아니다. 같은 action을 위조할 수도 있으므로 수신 내용은 발신자 확인 전까지 신뢰하지 않는다. [읽기 프로토타입](../prototype/hscan-diagnostic-broadcast/README.md)은 이 방송만 수동으로 구독한다.

## 무엇을 가져올 수 있는가

| 기능 | JS 이미지에서 직접 확인한 근거 | 연결과 다음 확인 |
|---|---|---|
| 차량 설정·주행 정보·진단 | 세 종류의 데이터 제공자가 외부 공개로 선언됐다. 각 provider에는 쓰기 권한이 지정되어 있고, 별도의 읽기 권한은 해당 선언에서 보이지 않는다. | 공개 authority 후보와 연결된 URI 26개를 좁혔고 provider query 코드 여러 곳에서 변경 감시 URI 설정도 확인했다. 반환 데이터, 내부 호출 조건, 실제 통지 발행은 미확인이다. |
| 차량 시스템 서비스 | `TAppService`는 system shared UID의 앱에서 Binder Stub 27개 메서드를 제공한다. 별도 서비스 permission이나 exported 속성은 없지만 API 17 intent-filter 기본값에 따른 외부 바인딩 후보이다. `IviService`는 exported이나 확인된 Binder는 일반 Binder다. | TAppService의 조회 두 개만 프로토타입에 연결했다. 실제 바인딩과 호출 제한은 미확인이다. IviService는 공개 선언만으로 앱 데이터 API가 있다고 보지 않는다. |
| 블루투스 오디오 | 음악 서비스의 Binder 인터페이스에 재생 상태·시간 조회 및 재생 시작 메서드가 선언되어 있다. 해당 음악 서비스 자체는 외부 비공개로 선언됐다. | 직접 바인딩 외에도 상태 방송, 다른 서비스 또는 리스너, 후킹 경로를 조사한다. 메서드 선언만으로 호출 성공을 의미하지 않는다. |
| 공조 | 공조 앱은 차량 상태·진단·공조 권한을 요청한다. 분석된 클래스 선언에 getter, setter와 listener가 있다. | 상태 조회·이벤트 관찰·설정 변경의 후보이다. 해당 클래스가 외부 앱에 제공되는지, 서비스 연결과 권한이 무엇인지는 미확인이다. |
| 미디어·사운드 연결 | 원격제어 인터페이스에 명령 listener 등록과 별도의 상태 전달 메서드가 선언되어 있다. | listener는 명령을 받는 방향이고 상태는 manager에 전달한다. 서비스 제공자와 외부 앱의 상태 수신 경로는 추적 중이다. |
| 시스템 방송·속성·파일·소켓 | 화면 및 시스템 상태 action, 차량 관련 property와 소켓 관련 문자열이 보인다. | 송신자·수신자, 키와 실제 데이터의 관계를 추적할 단서다. 문자열만으로 접근이나 기능 동작을 확인할 수 없다. |

공개 provider는 데이터를 DB에 기록한 값으로 제공할 수도 있으므로, 조회가 되더라도 곧바로 실시간 차량 신호라고 간주하지 않는다. 수정 메서드의 존재도 차량 설정이나 실차 상태의 실제 변경을 증명하지 않는다.

## 조사 대상과 버전의 한계

입력은 로컬 업데이트 카탈로그에서 JS 분기로 구분한 시스템 스냅샷과 설정이다. 카탈로그의 JS 버전은 2026년 값이고 같은 분기의 설정에는 2020년 값이 들어 있다. 두 값의 관계와 이 이미지가 현재 실차에 설치된 빌드와 같은지는 확인되지 않았다. 스냅샷의 차량 서비스 APK에는 Android 4.2.2 형태의 버전명과 API 17 설정이 있으나, 이 역시 실차 런타임을 직접 확인한 결과는 아니다.



별도 업데이트 패키지의 내부 ZIP은 암호화 표시 때문에 열지 못했다. 이번에 확인한 스냅샷은 앱 영역이며, 파일시스템 루트에서 앱 디렉터리와 복구용 디렉터리가 확인됐다. 전체 파일 목록은 APK 84개, ODEX 84개 및 기타 파일 1개다. 스냅샷 파일 목록에는 별도의 HSCAN 실행 파일이나 framework 디렉터리가 없다. 동일 빌드의 전체 framework와 시스템 파티션을 확보한 것은 아니다. 다른 제품의 이미지와 속성은 JS 기능 근거로 사용하지 않는다.

## 아직 조사하지 않은 범위

이 문서는 전체 펌웨어 감사 결과가 아니다. 파일시스템을 확장·검사한 대상은 JS `snapshot.sparse.img`와 `qb_data.sparse.img`다. 앱 스냅샷 안에서는 선택한 앱의 manifest와 일부 ODEX 코드를 우선 확인했다. 다음 항목은 아직 분석하지 않았다.

- JS의 `hscand` 실행 파일과 HSCAN 서비스 구현·권한, CAN 프레임과 실차 신호 경로. 앱 측 HSCAN 호출 일부는 위에서 확인했다.
- snapshot에 존재하는 APK·ODEX 전체의 코드 분석과 기능별 호출 흐름. 파일명 인벤토리는 작성했다.
- 부트로더·DSP 이미지의 내부 내용. `qb_data.sparse.img`는 확장 및 파일시스템 목록까지 확인했다.
- MICOM 이미지와 시스템 부팅 설정의 기능 연결.
- 암호화된 `update_package.zip` 내부와 snapshot 외부 파티션·전체 framework
- JS 실차에서의 ADB 조회, HSCAN 서비스 연결, CAN 값 수신 및 기능 동작

저장소의 다른 AVD 조사 자료와 로그에는 HSCAN 관련 이름과 호출 흔적이 검색된다. 그러나 그 자료의 이미지·런타임이 이번 JS 펌웨어와 같다는 연결을 검증하지 않았으므로, 이 보고서에서는 JS 동작 근거로 사용하지 않는다.

## API 17 검증물의 제안 범위

| 후보 | 호스트·컴파일 단계에서 확인할 것 | 별도 런타임 증거가 필요한 것 |
|---|---|---|
| 차량 설정·진단 provider 읽기 | API 17 SDK로 `ContentResolver.query`를 사용하는 코드를 컴파일한다. 테스트용 가짜 provider나 대역으로 성공·빈 결과·권한 거부·잘못된 경로 처리를 검증한다. 이미지에서 확인된 주소를 입력 후보로 사용한다. | 실제 provider의 URI 매칭과 내부 권한 검사, 반환 컬럼·데이터 존재, 데이터의 갱신 시점. 변경 알림은 실제 통지가 발행되는지도 확인해야 한다. |
| 차량 서비스 바인딩과 호출 | 서비스 연결과 해제, binder 없음·연결 실패·예외 처리의 상태 전이를 대역으로 검증한다. 확인된 인터페이스 선언을 바탕으로 별도 stub을 만들면 컴파일 연결을 확인할 수 있다. | 서비스가 실제 등록됐는지, 반환 Binder의 인터페이스와 호출자 검사, 메서드별 효과. 바인딩 성공을 기능 호출 성공으로 간주하지 않는다. |
| HSCAN 어댑터와 리스너 | 확보된 시그니처만 stub 또는 reflection 계약으로 분리하고, 대역 이벤트의 등록·해제와 오류 처리를 확인한다. 실제 서명·구현은 대상 framework를 대조해야 한다. | 어댑터 로딩과 연결, 리스너 등록 권한, 이벤트 발생 여부, 수신 값의 단위와 유효성. 실제 값 조회나 신호 설정 성공 여부는 별도다. |

위 표의 provider 읽기 후보는 이후 작은 라이브러리로 구현했다. API 17 SDK 기준 Java 7 컴파일과 순수 Java 가짜 source 검사 49개를 통과했다. 허용 목록은 외부 공개가 manifest에서 확인된 URI 26개로 한정했고, 공개가 확인되지 않은 4개는 제외했다. Android 연결부와 실제 provider는 호스트 검사에서 실행하지 않았다. 이후 서비스와 HSCAN 읽기 검증물도 추가했으며, [후속 보고서](api_access_report_2026-11-21.md)에서 현재 상태를 확인할 수 있다. 차량 상태를 바꾸는 요청의 실차 검증은 별도 구체안과 승인 범위에서 다룬다.

### provider 읽기 구현 결과

[읽기 전용 프로토타입](../prototype/provider-read/README.md)은 DEX에서 찾은 30개 URI 문자열 중 manifest의 `exported="true"` authority와 일치하는 26개만 후보로 허용하고, 공개가 확인되지 않은 4개는 제외한다. 호출자가 명시적으로 조회하기 전에는 provider에 접근하지 않는다. 정상·빈 결과·null cursor·권한 거부·허용되지 않은 주소·기타 오류를 구분하고 커서를 닫는다. 최대 50행·64개 컬럼을 결과로 반환하며 행이 더 있으면 표시한다. 쿼리 실행에 걸리는 시간이나 provider 내부 작업까지 제한하는 것은 아니다.

JDK 17의 `javac`와 API 17 `android.jar`를 사용해 Java 7 대상 컴파일을 통과했다. 순수 Java 가짜 source 검사 49개를 통과했으며 증거표의 공개 후보 26개와 코드 허용 목록이 정확히 일치하는 것도 확인했다. Android `ContentResolver` 연결부의 런타임 실행, APK 설치, 실제 provider 접근과 차량 값은 확인하지 않았다. 컴파일용 SDK만으로 Android 실행을 증명하지 않는다.

## JS 업데이트 파일의 식별

JS 업데이트 분기 파일의 경로, 크기, SHA-256 및 형식 판독 결과는 [파일 목록](../evidence/js_update_files_2026-11-21.tsv)에 기록했다. 판독은 형식 후보이며 서명 오인 가능성이 있다.

- MICOM 파일은 약 1.05 MB이며 형식 판독은 일반 데이터다. 관련 안내 파일은 MICOM 업데이트 파일로 지정한다. 문자열에서 CAN·진단 관련 단서를 찾았으나 코드 흐름을 복원한 것은 아니다.
- 시스템 ZIP의 중앙 디렉터리에는 `update.zip`과 `otacerts.zip` 두 항목이 있으며 모두 암호화 표시가 있다. 이름과 크기는 확인했지만 내용을 확인한 것은 아니다.

## 수행한 분석과 남은 일

현재 범위에서 라디오, DMB, GPS 위치/NMEA와 모뎀 등 보조 펌웨어는 제외한다. 이들에 대한 원시 증거 파일은 보존하되 이 문서의 조사 대상·완료 기준에는 포함하지 않는다.

원본 sparse 이미지를 임시 raw 이미지로 확장하고 `e2fsck -fn`으로 읽기 전용 검사를 수행했다. 앱 APK와 ODEX를 추출해 manifest, 인터페이스 선언과 문자열을 확인했다. APK는 별도 ODEX를 사용하며, 추출한 DEX는 Adler-32 검사를 통과했지만 SHA-1 일치는 확인되지 않았다.

JADX는 선언 일부를 출력했지만 Android 4.2 최적화 명령을 해석하지 못하는 메서드가 많아 분석 명령이 오류로 끝났다. 복원 실패를 표시하는 도구 생성 코드는 원본 동작의 근거로 사용하지 않았다. baksmali deodex도 동일 빌드 framework 클래스가 없어 일부 quickened 호출을 복원하지 못했다. 이후 API 17 opcode를 보존한 원 ODEX를 직접 확인해 provider query의 `setNotificationUri`, `TAppService` Binder Stub과 구현 메서드, `IviService.onBind`를 확인했다. 이 방식으로도 앱 UID와 일반 앱 호출 결과, 하위 manager의 모든 조건을 확인한 것은 아니다.

별도 `qb_data.sparse.img`는 raw로 확장하고 읽기 전용 파일시스템 검사를 통과했다. 디렉터리 목록에는 루트와 `lost+found`만 나타났다. 삭제된 데이터나 비파일 영역까지 분석한 것은 아니다. 파일 목록은 프로젝트의 `evidence`에 보관했다. 직접 작성한 ext4 목록 도구는 기존에 추출한 APK와 ODEX 각 1개의 SHA-256 일치로 확인했지만 전체 파일 내용까지 검증한 것은 아니다.

후속 조사에서 provider 삽입·수정·삭제 본문과 그 뒤의 알림 후보 호출을 추가 확인했다. 최적화 호출의 정확한 이름과 실제 알림 발행은 미확인이다. [후속 보고서](api_access_report_2026-11-21.md#provider-쓰기와-hscan-소켓-추가-조사)에 현재 증거와 남은 범위를 기록했다. Binder 하위 동작과 같은 JS 이미지의 framework 및 native/HSCAN hook 접점도 계속 추적한다. API 17 연결 모듈의 컴파일은 완료했지만 실차 연결·앱 설치·차량 상태 변경·펌웨어 쓰기는 수행하지 않았다.

## 부록: 재현을 위한 파일과 식별자

원본 경로는 `/Users/horyeong/projects/car` 기준이다. 임시 파일은 후속 분석을 위한 작업물이며 영구 보관을 보장하지 않는다.

| 자료 | 경로 또는 설명 | SHA-256 |
|---|---|---|
| 업데이트 카탈로그 | `nav_5gen/firmware/Veloster_2018_BlueLink.ver` | `856d76de74d0ce0ae824d1d447145ca3d93a48b26305365488627d5900b258f5` |
| JS 설정 | `nav_5gen/firmware/DAUDIOPLUS/kor/js/update/update.ini` | `4b8860c875d8d3bb71c8f0be8a626579905165a118e4e6afa0758c013c59bb73` |
| JS 앱 스냅샷 | `nav_5gen/firmware/DAUDIOPLUS/kor/js/update/system/snapshot.sparse.img` | `bb2ec34f987fec839b217a361c70ff88dc3d8465503a9c1c56b02dac038b650c` |
| JS 업데이트 패키지 | `nav_5gen/firmware/DAUDIOPLUS/kor/js/update/system/update_package.zip` | `2268cdb1951add40dcc67ebcb3fba9fc546cce5bd1a0dd0b511720d6d6496c74` |
| 확장 스냅샷 | `/private/tmp/js-api-snapshot-20261121.raw` | `97f9293298d90489a428a6f0809b98afb22d40a6833bc50af0d58307b06528cb` |

카탈로그의 버전은 `JS.KOR.SOP.V141.260114.STD_H`, 설정의 버전은 `JS.KOR.0000.V119.200925`다. 확장 이미지의 크기는 201,326,592바이트다.

검토한 앱은 스냅샷의 `/app`에서 추출했다. 아래 해시는 각각 APK와 같은 이름의 ODEX 순서다.

| 앱 | APK SHA-256 | ODEX SHA-256 |
|---|---|---|
| `BTAudio` | `24780f5749a147fc27ea9aca69a4f845d4654772defcf48349d1206d0ee3c5fb` | `e550e019f5c5478bb317301c3defea29f59243cd101d5434ff3b013929d8067e` |
| `HKMC_TelematicsProvider` | `1e2d935e5faacbe813a078f182530f90554aaf50b4003bdc365e57f361f946da` | `094f4dc95d887212a771ada03fe201f3cb1571678f71384e36ce7c7842a4ef0b` |
| `HKMC_Climate` | `118f353de1ce8793114086dc811fd960df8e2cc870a0133700c30d551c08cfa8` | `f07d835fb159b27ee11107efb772ca77b7d3947b75b1883553eee8026bd95ed4` |
| `Mobis_AutoService` | `3ce65ef1b970fe4a70742842dc9de37458a2f5b87a8c544360675e6a3c28ae05` | `5bd3da0e6742903b71e5fbf0f6b800264c7847c8f94423e447ec4d29f483cd9b` |

초기 네 URI 외에 JS provider DEX에서 총 30개 `content://` 문자열을 확인했다. manifest에서 `exported="true"` authority와 맞는 26개는 [URI 증거표](../evidence/provider_uri_candidates_2026-11-21.tsv)에 모아 API 17 읽기 클라이언트 허용 후보에 반영했다. 나머지 4개는 `exported` 기본값 상태의 provider에 연결되어 외부 조회 허용 목록에서 뺐다. DEX 문자열은 URI matcher의 성공이나 내부 권한 검사를 증명하지 않는다. `can_id` 이름은 진단 요청·응답 식별자를 암시하지만 실제 CAN ID 값이나 실차 지원 여부를 확인하지 않았다.

주요 manifest 식별자는 `VehicleSettingProvider`, `DrivingInfoProvider`, `DiagnosisProvider`, `com.mobis.auto.server.IviService`, `MusicService`다. provider 쓰기 권한은 `com.hkmc.telematics.service.util.db.common.permission.WRITE`이며 `signatureOrSystem`으로 선언되어 있다. 추출물과 분석 결과는 각각 `/private/tmp/js-api-apk-evidence-20261121`, `/private/tmp/js-api-dex-evidence-20261121`, `/private/tmp/js-api-jadx-run-20261121`에 있다.

추가 분석 파일의 SHA-256: `HKMC_TAppVRM.odex` `961572ee3b29443b1ade7175f9fae731911bda2387d7bb7f39ae622b636de600`, `HKMC_TAppService.odex` `724a34efe8923dbd6edc0e9fa187ee441427574eb6af043375c7267b5d231cb8`, `qb_data.sparse.img` `e37c0ea97976605f17ae40894ddca7c3f99769981635f5ce94c3855a6b3e08e8`, 확장본 `1e1852dc7f1f5a647c6e3324978e07f72af50e2e1f4d5e9265afb7d7495dadef`, `micom_sw.bin` `086d43720851ece7c9c3b7a1a8793bd8e2c8467ca0fdfe8c8454cf9eb890c13e`.

