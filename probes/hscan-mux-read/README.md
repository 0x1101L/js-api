# HSCAN 로컬 소켓 읽기 프로토타입

> **HMD5 기준 (2026-11-26):** 현재 HMD5 이미지에서 이 socket endpoint, 접근 UID/정책, raw 입력 framing은 확인되지 않았다. 과거 비교 이미지의 parser는 출처 이력일 뿐 현재 HMD5 규격이 아니다. 이 모듈은 raw bytes 후보로만 남긴다. [현행 기준](../../@memory/10_specification/current_hmd5_baseline_2026-11-26.md)

이 모듈은 `hscand`가 여는 `hscan_mux` 로컬 소켓에 연결해 수신 바이트를 읽는 API 17 후보 구현이다. 출력 스트림이나 쓰기 메서드를 제공하지 않으며, 프레임을 보내거나 차량 기능을 호출하지 않는다. 읽은 바이트는 원시 데이터로 반환한다.

보유한 V141 비교 이미지의 `hscand`는 로컬 서버 두 개를 만들고 서로 다른 접속 처리기를 등록한다. 명령어와 문자열 주소를 대조하면 첫 서버는 `hscan_mux`이며, 접속은 목록에 추가된다. 장치 입력을 누적·검사한 후 분기하는 코드와, 목록을 순회해 각 클라이언트에 버퍼를 쓰는 콜백을 정적으로 연결했다. 소켓의 실제 존재·접속과 수신 데이터는 아직 실차에서 확인하지 않았다. 이 바이너리는 JS 제품 설정을 포함하지만 기본 빌드 식별자가 HyundaiB인 비교 이미지에서 나왔다.

데몬은 소켓 생성 시 namespace 인자로 0을 넘긴다. [Android 소켓 선언](https://android.googlesource.com/platform/system/core/+/dd7bc3319deb2b77c5d07a51b7d6cd7e11b5beb0/include/cutils/sockets.h)에서 0은 abstract namespace이므로 현재 프로토타입의 선택을 지지한다. OEM 라이브러리가 같은 계약을 따르는지와 JS 실차의 daemon이 같은지는 미확인이다. 사용자가 `connect()`를 직접 호출할 때만 접속한다. [상세 근거](../../evidence/hscand_data_flow_2026-11-21.txt).

## 검사

프로젝트 루트에서 실행한다.

```sh
sh probes/hscan-mux-read/check.sh
```

이 검사는 Android 4.2.2/API 17 SDK 기준 Java 7 컴파일과 가짜 소켓을 이용한 호스트 동작을 확인한다. 실제 앱 설치, 소켓의 실차 존재, SELinux·호출 UID 접근, 프레임 수신·해석은 확인하지 않는다. 연결 후 `read()`는 데이터가 올 때까지 대기할 수 있다.

## Raw byte stream과 신호 해석 경계 (2026-11-23)

`read()`가 공개하는 것은 소켓 입력 스트림에서 반환된 바이트 청크뿐이다. 호출자는 그 청크를 완전한 프레임, 특정 CAN 메시지, 단위가 정해진 차량 신호 또는 전체 CAN 데이터라고 간주할 수 없다. stream read는 전송 write 경계와 같다는 보장이 없고, 이 모듈은 청크를 모아 프레임 경계를 찾거나 checksum을 확인하거나 신호 값을 변환하지 않는다. `hscan_mux`의 이름도 전체 CAN 프레임을 제공한다는 보장이 아니다.

현재 저장소의 JS 전용 근거는 JS 앱 스냅샷이 HSCAN getter로 속도와 누적 거리를 조회하고 단위 선택값(속도 0: 앱 선언상 km/h, 거리 1: 앱 선언상 km)을 전달한다는 내용이다([JS 호출 근거](../../evidence/js_soundhound_hscan_2026-11-22.md)). 이 단위 표기는 앱 코드에서 확인한 이름이지 실차 값 대조 결과가 아니다. 해당 JS 근거는 소켓 payload 형식이나 getter와 raw stream 사이의 연결을 설명하지 않는다.

기존 `hscand` 근거는 SHA-256 `c4290363e12d759d7ae983d0744285c7fc84e8d67e16b015f64d5b9071c9f335`인 V141 HyundaiB 기본 식별 비교 이미지다([정적 발췌](../../evidence/hscand_data_flow_2026-11-21.txt)). 해당 이미지의 특정 입력 경로는 시작 바이트 `0xff`, sender 및 checksum 검사를 하고, byte 6/7 관계와 계산된 레코드 길이를 검사한 뒤 버퍼를 로컬 클라이언트에 전달한다. 이는 그 비교 바이너리의 특정 경로에 관한 정적 결과이며 JS 규격이 아니다.

비교 HSCAN parser 문서는 CAN 메시지 인덱스 조회, 기대 길이 검사 및 차종별 parser 분기를 기록한다([비교 parser 발췌](../../evidence/hscan_parser_and_rpm_2026-11-21.txt)). 문서에 적힌 필드 byte 위치는 내부 parser frame의 인덱스이고 raw socket offset이라고 증명되지 않았다. 서로 다른 CAN profile 분기도 있어 JS 차량에서 어느 mapping을 쓰는지 확인되지 않았다. 따라서 여기서는 decoder, frame model, 신호 목록을 추가하지 않으며 CAN 신호 API를 약속하지 않는다.

신호 decoder를 추가하려면 현재 HMD5 입력에서 socket record boundary, raw record와 parser 입력의 대응, 선택되는 message/profile, 각 field encoding·scale·unit 및 invalid/stale 처리를 직접 확인해야 한다. 별도 사용자 제공 capture를 이용할 때는 그 실행의 firmware identity·조건과 기대값 출처를 분리해 기록한다. 과거 비교 빌드만으로 HMD5의 mapping을 추정하지 않는다.

## 연결과 수신 계약 (2026-11-23)

기존 `connect()`는 호환성을 위해 무기한 대기할 수 있는 동기 호출로 유지한다. `connect(timeoutMillis)`는 양수 밀리초 동안 연결 결과를 기다리며, 제한을 넘으면 `SocketTimeoutException`을 반환한다. 호출 스레드가 인터럽트되면 `IOException`을 반환하고 인터럽트 상태를 복원한다. 취소된 연결이 나중에 끝나면 작업 스레드가 소켓을 닫는다. 성공한 연결은 호출자에게 소유권을 넘기며 호출자가 닫아야 한다. 취소·결과 전달을 위한 잠금 안에서는 소켓 I/O를 수행하지 않는다.

연결 작업이 OS에서 무기한 막히면 제한 시간이 지나도 그 데몬 스레드와 소켓은 연결이 돌아올 때까지 남고, 이 구현은 연결을 강제로 중단하지 않는다. 나중에 닫기가 막혀도 호출자는 기다리지 않지만 작업 스레드는 남는다. 반복 시도는 스레드와 소켓을 누적할 수 있으므로 제한해야 한다. 스케줄링 지연이나 소켓 생성 등으로 엄격한 실시간 상한은 보장하지 않으며 UI 스레드에서 호출하지 않는다.

연결 후 `setReadTimeout(milliseconds)`로 개별 읽기의 대기 제한을 설정한다. 0은 제한 없음이며 음수는 거부한다. 연결 시간 제한과는 독립적이다. `read`를 반복해 여러 바이트 묶음을 받을 수 있고 반환값 -1은 스트림 종료다. 각 읽기는 프레임 경계나 전체 CAN 신호를 보장하지 않는다. `close()`는 중복 호출할 수 있으며 다른 스레드의 대기 중인 읽기를 종료하도록 소켓을 닫는다. 실제 Android 기기에서 종료·시간 제한의 동작은 아직 확인하지 않았다.

호스트 검사는 가짜 소켓을 이용해 여러 읽기와 EOF, 연결·스트림 생성 실패, 읽기 제한 전파, 연결 시간 초과, 인터럽트, 차단된 닫기, 늦은 연결 정리 및 성공과 취소의 경합을 확인한다. 대역의 결과는 Android 소켓 구현이나 실차 접근을 증명하지 않는다.
