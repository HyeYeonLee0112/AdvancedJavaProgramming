# 영화 예매

상영 중인 영화를 찾고, 회차와 좌석을 골라 예매하는 데스크톱 서비스입니다. 회원은 모의 결제로 예매를 확정하고 본인 예매를 조회하거나 취소할 수 있습니다.

Eclipse에서 Java Swing과 FlatLaf로 화면을 개발하고, Java 소켓 서버와 MySQL로 예매를 처리하는 프로젝트입니다.

- [구성 문서와 작업 순서](docs/README.md)

## 예매 과정에서 다룬 문제

| 상황 | 서버의 처리 | 테스트에서 확인하는 결과 |
| --- | --- | --- |
| 같은 영화의 상세 요청이 한꺼번에 들어온다 | 영화 번호별로 진행 중인 조회를 공유한다. | 동시 요청 4개에 조회 함수 호출 1회 |
| 두 회원이 같은 좌석을 포함해 요청한다 | 좌석 묶음 전체를 검사하고 충돌한 좌석 번호를 반환한다. | 두 요청 중 1건만 성공하고 실패한 요청의 단독 좌석에는 점유가 남지 않음 |
| 예매를 저장한 직후 연결이 끊긴다 | 회원과 요청 번호로 기존 결과를 찾는다. | 같은 내용으로 재전송해도 예매 1건과 확정 좌석 2개 유지 |

### 1. 같은 영화의 동시 조회를 한 번으로 합치기

캐시가 비어 있을 때 여러 사용자가 같은 영화의 상세 창을 열면 첫 조회가 끝나기 전에 다음 조회가 시작될 수 있습니다. [MovieDetailCache](cinema/src/main/java/cinema/server/movie/MovieDetailCache.java)는 영화 번호별로 조회 작업(`FutureTask`)을 먼저 등록합니다. 뒤따르는 요청은 진행 중인 작업의 결과를 기다립니다. 다른 영화는 기다리지 않고 조회할 수 있습니다.

성공한 상세 정보만 5분간 보관합니다. 실패하거나 영화를 찾지 못하면 다음 요청에서 다시 조회합니다. [MovieService](cinema/src/main/java/cinema/server/movie/MovieService.java)는 잔여석과 좌석 점유 상태를 매번 DB에서 읽습니다.

[MovieServiceCheck · checkSharedDetail](cinema/src/test/java/cinema/server/movie/MovieServiceCheck.java#L28)는 조회 횟수를 세는 함수로 동시 요청 4개가 같은 결과를 받고 함수가 한 번만 실행되는지 검사합니다. 이 수치는 테스트 함수 호출 횟수이며 실제 MySQL 응답 시간은 측정하지 않았습니다.

### 2. 한 자리만 겹쳐도 좌석 묶음 전체 보호하기

한 회원이 A1·A2를, 다른 회원이 A1·A3를 동시에 선택했다고 가정합니다. A1을 먼저 확보한 회원만 결제로 넘어가야 합니다. 다른 회원의 나머지 한 자리는 누구나 선택할 수 있어야 합니다.

- [SeatHoldService](cinema/src/main/java/cinema/server/booking/SeatHoldService.java)는 회원과 회차 순으로 DB 행을 잠그고, 잠금 대기 후 DB 시각으로 좌석을 검사합니다. 한 자리라도 충돌하면 전체 요청을 거절합니다.
- [seat_claims](cinema/db/showtimes.sql)는 회차와 좌석 번호의 조합을 기본 키로 사용합니다. 임시 확보는 기본 5분이며 상영이 더 일찍 시작하면 시작 시각에 만료됩니다. 같은 시도 번호로 재요청해도 만료 시각은 늘어나지 않습니다.
- 해제와 확정 시 확보 번호를 함께 확인합니다. 먼저 확보한 회원의 늦은 해제 요청이 다음 회원의 좌석을 풀 수 없도록 합니다.

[BookingSocketCheck · checkConcurrentHolds](cinema/src/test/java/cinema/server/booking/BookingSocketCheck.java#L201)는 두 회원의 요청을 동시에 보내 충돌 좌석이 A1인지, 실패한 회원만 선택한 좌석의 점유가 0건인지 확인합니다. [재확보 검사](cinema/src/test/java/cinema/server/booking/BookingSocketCheck.java#L270)는 만료·해제 후 새 회원의 점유가 유지되는지 확인합니다.

현재는 같은 회차에서 서로 다른 좌석을 고른 요청도 잠시 기다릴 수 있습니다. 좌석 단위 잠금과의 처리량 비교는 아직 수행하지 않았습니다.

### 3. 응답을 받지 못한 예매 복구하기

서버가 예매를 저장한 직후 연결이 끊기면 사용자는 성공 여부를 알 수 없습니다. [BookingService](cinema/src/main/java/cinema/server/booking/BookingService.java)는 같은 회원이 같은 요청 번호로 다시 요청하면 좌석 확보의 만료 여부보다 기존 예매를 먼저 확인합니다.

1. 최초 확정 요청에 고유한 `requestId`를 담습니다. [bookings](cinema/db/bookings.sql)는 회원 번호와 요청 번호의 조합을 고유하게 유지합니다.
2. 응답이 끊기면 `FIND_BOOKING_ATTEMPT`로 본인의 저장 결과를 조회할 수 있습니다. 조회 시점에 기록이 없으면 `NOT_CONFIRMED`를 반환합니다.
3. 서버는 동일한 요청 번호와 내용으로 재전송된 요청에 기존 예매를 반환합니다. 같은 번호로 좌석이나 결제수단을 바꾼 요청은 거절합니다.

[응답 유실 검사](cinema/src/test/java/cinema/server/booking/BookingSocketCheck.java#L341)는 MySQL 저장을 확인한 직후 응답을 읽지 않고 연결을 닫습니다. 이후 확보 시간이 지나도 기존 상세와 금액이 복구되고 예매 1건, 확정 좌석 2개가 유지되는지 확인합니다. 검증 범위는 모의 결제와 예매 기록입니다.

### 4. 예매와 좌석 상태를 함께 저장하고 복구하기

[TransactionManager](cinema/src/main/java/cinema/server/db/TransactionManager.java)는 좌석 확보·해제, 예매 확정·취소에 같은 저장 규칙을 적용합니다. 한 요청에서 함께 바뀌는 데이터는 같은 DB 연결을 사용합니다. 서비스가 성공으로 판정할 때만 저장하고, 일부 좌석만 변경되거나 예외가 발생하면 요청 직전 상태로 되돌립니다.

- [확정 실패 검사](cinema/src/test/java/cinema/server/booking/BookingSocketCheck.java#L301)에서 좌석 저장 도중 오류를 발생시켜 예매 본문만 남는지 확인합니다.
- [취소 실패 검사](cinema/src/test/java/cinema/server/booking/BookingSocketCheck.java#L480)에서 좌석 삭제 오류와 해제 수량 불일치를 각각 재현합니다. SQL 실행에 성공해도 해제 수량이 부족하면 취소를 되돌립니다.
- [취소 재요청 검사](cinema/src/test/java/cinema/server/booking/BookingSocketCheck.java#L438)에서 취소 내역과 최초 결제 정보를 보존하고, 재판매된 좌석이 이전 취소 요청의 영향을 받지 않는지 확인합니다.

## 서버 구현과 검증

| 영역 | 구현 내용 |
| --- | --- |
| [소켓 서버](cinema/src/main/java/cinema/server/ServerMain.java) | 작업 스레드 4개와 대기열 16칸을 사용합니다. 연결 하나에서 명령 하나를 처리하고 소켓 읽기 대기 시간을 5초로 제한합니다. |
| [인증과 권한](cinema/src/main/java/cinema/server/auth/AuthService.java) | 회원별 무작위 솔트와 PBKDF2로 비밀번호를 검증합니다. 로그인 세션은 서버 메모리에서 30분간 유지합니다. 관리자 로그인과 현재 권한 확인, 로그아웃에 따른 세션 폐기를 지원합니다. |
| [서버 요금 계산](cinema/src/main/java/cinema/server/booking/QuoteCalculator.java) | 1인 12,000원에 심야 시작 회차(22시 이상 또는 06시 미만) 10% 할인을 적용합니다. 확정 직전 금액을 다시 계산하고 고객이 확인한 금액과 다르면 승인을 보류합니다. |
| [예매 내역과 소유권](cinema/src/main/java/cinema/server/booking/BookingDao.java) | 로그인 세션의 회원 번호로 조회·취소 대상을 제한합니다. 취소해도 당시 좌석명과 결제 금액은 보존합니다. |

**검증 방법** — [MovieServiceCheck](cinema/src/test/java/cinema/server/movie/MovieServiceCheck.java)는 서버나 DB 없이 실행합니다. [BookingSocketCheck](cinema/src/test/java/cinema/server/booking/BookingSocketCheck.java)는 전용 MySQL 스키마 `cinema_s7_test`와 로컬 5100 포트를 사용합니다. 테스트 데이터를 생성하고 오류 재현용 트리거를 사용하므로 별도 테스트 DB에서 실행합니다. 회원 권한을 읽을 수 있도록 [member_roles.sql](cinema/db/member_roles.sql)도 적용합니다.

## 아키텍처와 디자인 패턴

```text
영화 예매 시스템
│
├─ 시스템 아키텍처
│   └─ Client-Server Architecture
│       ├─ Swing Client
│       ├─ Java Socket Server
│       └─ MySQL
│
├─ 내부 아키텍처
│   └─ Layered Architecture
│       ├─ 요청 처리 계층
│       ├─ 비즈니스 계층
│       └─ 데이터 접근 계층
│
├─ 화면 설계 패턴
│   └─ MVC 원칙 부분 적용
│
└─ 세부 설계 패턴
    ├─ Service Layer
    ├─ DAO
    └─ DTO
```

### 서버 설계 결정

- [ADR 0001 · 응답 객체 생성 책임](docs/server/decisions/0001-response-dto-in-service.md) — 최초 예매와 내역 조회가 동일한 방식으로 상세 정보를 구성하도록 서비스에서 응답을 만듭니다.
- [ADR 0002 · 트랜잭션 공통화](docs/server/decisions/0002-transaction-manager.md) — 네 작업의 저장·복구 절차를 한 곳에서 관리하고, 업무별 성공 조건은 서비스에 둡니다.
- [ADR 0003 · 생성자 주입](docs/server/decisions/0003-service-constructor-injection.md) — 서버 시작 시 서비스를 생성하고 요청 처리기에 전달해 세션과 캐시를 공유합니다.
