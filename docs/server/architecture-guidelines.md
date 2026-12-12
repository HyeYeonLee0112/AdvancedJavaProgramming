# 영화 예매 서버 아키텍처 설계 지침

새 기능을 구현하거나 기존 서버 코드를 검토할 때 사용한다. **서비스는 업무 결과를 결정하고, DB 변경을 함께 저장할 범위를 정한다.** 요청 처리기는 데이터를 읽고 쓰며, DB 접근 코드는 조회와 저장을 수행한다.

적용 범위는 Java 소켓 서버다. 2026-12-12 기준 [프로젝트 구성](../architecture.md)과 아래 네 가지 설계 결정 기록(ADR)을 바탕으로 작성했다. 코드 예시는 `backend`의 `41ca8eb`에서 발췌했다.

| 구현할 때 먼저 물어볼 질문 | 적용 기준 | 결정 근거 |
| --- | --- | --- |
| 요청의 처리 순서와 성공 조건을 어디서 결정하는가? | 서비스가 업무를 조율한다. 요청 처리기는 소켓 입출력을, DAO는 SQL 실행을 담당한다. | [ADR 0004 · 서비스 계층](decisions/0004-service-layer.md) |
| 화면에 보낼 데이터는 어디서 만드는가? | 서비스에서 응답 객체(DTO)와 그 안의 요약·상세 정보를 만든다. | [ADR 0001 · 응답 DTO](decisions/0001-response-dto-in-service.md) |
| 도중에 실패하면 어떤 변경을 함께 되돌려야 하는가? | 함께 저장할 변경은 같은 DB 연결로 실행하고 `TransactionManager`에 성공 여부를 전달한다. | [ADR 0002 · 트랜잭션](decisions/0002-transaction-manager.md) |
| 어떤 객체가 같은 로그인 상태나 영화 캐시를 사용해야 하는가? | `ServerMain`에서 서비스를 만들고 필요한 객체에 생성자로 전달한다. | [ADR 0003 · 생성자 주입](decisions/0003-service-constructor-injection.md) |

## 1. 새 기능을 어디에 추가할까

먼저 요청 한 건의 성공 조건과 거절 사유를 적는다. 예매 취소라면 **본인의 예매 상태가 취소로 바뀌고, 해당 표에 기록된 좌석 점유가 모두 해제되어야 성공**이다. 이미 취소한 표를 재요청하면 기존 취소 결과를 반환한다.

아래 경로는 [cinema/src/main/java/cinema](../../cinema/src/main/java/cinema)를 기준으로 한다. 기존 기능에 속하는 명령이면 해당 패키지와 서비스를 먼저 살펴본다.

| 위치 | 맡는 일 | 피할 구현 |
| --- | --- | --- |
| `dto/<기능>/` | 요청·응답 필드와 오류 코드를 정의하고 입력값 자체를 검사한다. | DTO에서 DB를 조회해 현재 권한이나 잔여석을 판단한다. |
| `protocol/` | 영화·예매 명령과 소켓에 값을 쓰고 읽는 순서를 정의한다. | 서버에서 응답 필드 순서만 바꾸고 클라이언트는 기존 순서로 읽는다. |
| `server/ServerMain.java` | 서비스를 생성하고 요청 처리기에 연결한 뒤 명령을 분배한다. | 요청을 받을 때마다 인증 서비스를 새로 만든다. |
| `server/<기능>/*RequestHandler.java` | 요청을 읽고 서비스를 호출해 그 결과를 전송한다. | SQL을 실행하거나 결제 가능 여부를 판단한다. |
| `server/<기능>/*Service.java` | 권한·소유권과 업무 조건을 확인하고 저장 여부와 응답 내용을 결정한다. | 소켓에 직접 값을 쓰거나 각 메서드에서 저장·복구 절차를 다시 구현한다. |
| `server/<기능>/*Dao.java` | SQL을 실행하고 조회 행, 변경 건수, 식별값 등을 반환한다. | 화면용 상세 응답을 만들거나 여러 작업 중 일부만 저장한다. |

### 조회만 하는 기능

1. DAO가 DB에서 읽은 값을 서버 내부 조회 객체(`Row`)나 기본값으로 반환한다.
2. 서비스가 상태와 표시값을 결정하고 응답을 만든다. 같은 정보를 여러 경로에서 반환하면 공통 변환 메서드를 사용한다.
3. 요청 처리기가 응답을 약속된 순서로 보낸다. 결과가 없는 경우에는 해당 명령의 규격을 따른다. 상영작이 없으면 성공과 빈 목록을, 존재하지 않는 영화의 상세 요청에는 `MOVIE_NOT_FOUND`를 반환한다.

예를 들어 [ShowtimeDao](../../cinema/src/main/java/cinema/server/movie/ShowtimeDao.java)는 회차 시작 여부와 전체·점유 좌석 수를 읽는다. [MovieService.toSummary](../../cinema/src/main/java/cinema/server/movie/MovieService.java)는 잔여석을 계산하고 상태를 판단한다. 남은 좌석이 0개여도 이미 시작했다면 마감(`CLOSED`), 시작 전이라면 매진(`SOLD_OUT`)이다.

**예외를 구분한다.** `AudienceCounts`와 `PriceQuote`처럼 계산과 검증에도 쓰는 공통 값은 재사용한다. 요청 형식을 해석할 수 없을 때는 처리기가 입력 오류를 직접 보낼 수 있다. 클라이언트가 소켓에서 읽은 값으로 응답 객체를 복원하는 코드도 유지한다.

## 2. 예매 취소 한 건으로 구현 흐름 따라가기

### 서버 시작 시 필요한 객체를 연결한다

[server/ServerMain.java](../../cinema/src/main/java/cinema/server/ServerMain.java)

요청을 받기 전에 서비스를 만들고 각 처리기에 전달함. 아래는 로그인과 예매에 관련된 줄만 발췌했다.

```java
AuthService authService = new AuthService();
MockPaymentService paymentService = new MockPaymentService();

SeatHoldService seatHoldService = new SeatHoldService(authService);
BookingService bookingService = new BookingService(authService, paymentService);

AuthRequestHandler authHandler = new AuthRequestHandler(authService);
SeatHoldRequestHandler holdHandler = new SeatHoldRequestHandler(seatHoldService);
BookingRequestHandler bookingHandler = new BookingRequestHandler(bookingService);
```

로그인, 좌석 확보, 예매는 같은 `authService`를 사용한다. 인증 서비스를 따로 만들면 로그인 때 발급한 토큰을 다른 세션 저장소에서 찾게 된다. 영화 상세 캐시도 같은 `MovieService`를 통해 공유한다. 서비스 내부 전용 DAO와 계산기는 기존 위치에 두고, DB 연결은 요청 간에 공유하지 않는다.

### 요청 처리기는 읽고 호출하고 전송한다

[server/booking/BookingRequestHandler.java](../../cinema/src/main/java/cinema/server/booking/BookingRequestHandler.java)

세션 토큰과 예매번호를 읽어 서비스에 전달하고 취소 결과를 전송함.

```java
// 세션 토큰과 예매번호를 전달하고 전체 취소 결과를 응답함
public void cancelBooking(DataInputStream input, DataOutputStream output) throws IOException {
    BookingNumberQuery request = BookingProtocol.readBookingNumberRequest(input);
    CancelBookingResult result = service.cancelBooking(request.sessionToken(), request.bookingNumber());
    BookingProtocol.writeCancelBookingResult(output, result);
}
```

### 서비스가 저장 여부를 결정한다

[server/booking/BookingService.java](../../cinema/src/main/java/cinema/server/booking/BookingService.java)

세션과 예매번호를 검사하고 예매 상태 변경과 좌석 해제를 한 작업으로 처리함. 아래는 `cancelBooking`에서 입력 검사를 마친 뒤의 코드다.

```java
long memberId = member.orElseThrow();
try (TransactionManager transaction = TransactionManager.begin()) {
    Connection connection = transaction.connection();
    CancelBookingResult result = cancelWithinTransaction(connection, memberId, bookingNumber);

    boolean cancelled = result.success();
    transaction.finish(cancelled);
    return result;
} catch (SQLException | IllegalStateException error) {
    System.err.println("예매를 취소하지 못했습니다.");
    return CancelBookingResult.failure(BookingErrorCode.SERVER_ERROR);
}
```

- **같은 연결을 전달한다.** `cancelWithinTransaction`에서 회원 → 회차 순으로 잠그고 잠금 후 예매 상태를 다시 읽는다. 이 작업에 참여하는 모든 DAO는 전달받은 `connection`을 사용한다. 단순 조회에 이 절차를 일괄 적용하지 않는다.
- **SQL 실행 결과와 업무 성공을 구분한다.** 두 좌석 중 한 자리만 해제되면 SQL 예외가 없어도 취소 실패다. `finish(false)`로 이번 작업이 변경한 예매 상태와 점유를 함께 되돌린다.
- **작업별 성공 기준을 확인한다.** 확보·확정·취소는 `result.success()`를 사용한다. [좌석 해제](../../cinema/src/main/java/cinema/server/booking/SeatHoldService.java)는 오류 코드가 없을 때 성공하므로 `errorCode.isEmpty()`를 사용한다.
- **정상 경로에서는 반환 전에 `finish`를 호출한다.** 예외로 중단되거나 호출을 빠뜨리면 [TransactionManager](../../cinema/src/main/java/cinema/server/db/TransactionManager.java)가 닫힐 때 미완료 작업을 되돌린다. 성공 응답만 먼저 반환하면 실제 DB 상태와 달라질 수 있다.

## 3. 신규 기능에 적용하는 예시

**관리자가 영화의 종영일을 수정하는 기능을 추가한다고 가정한다.** 아래는 설계 적용 예시이며 구현 완료 목록이 아니다.

| 순서 | 구현할 내용 | 확인할 실패 사례 |
| --- | --- | --- |
| 1. 요청 정의 | 토큰·영화 번호·종영일의 전달 순서와 날짜 미지정 표현을 정한다. | 잘못된 날짜와 미지정 날짜를 구분할 수 있는가? |
| 2. 서비스 연결 | `ServerMain`에서 기존 인증 서비스와 영화 조회 서비스를 관리자 업무를 맡을 서비스에 전달한다. | 별도의 인증 저장소나 영화 캐시가 생기지 않는가? |
| 3. 권한 확인 | 요청마다 [AuthService.requireAdmin](../../cinema/src/main/java/cinema/server/auth/AuthService.java)으로 세션과 현재 관리자 권한을 검사한다. | 로그인 후 권한이 회수된 회원의 요청도 거절하는가? |
| 4. 검증과 저장 | 개봉일과 영향을 받는 확정 예매를 확인한다. 검사와 변경이 한 작업이면 같은 연결을 사용하고 동시 예매와의 충돌 방지 방법을 정한다. | 날짜를 앞당길 수 없을 때 기존 종영일이 유지되는가? |
| 5. 응답과 캐시 | DB 저장이 확정된 뒤 공유한 `MovieService.invalidateMovie(movieId)`로 해당 영화의 상세 캐시를 비우고 서비스가 응답을 만든다. | 변경 실패 시 캐시를 유지하고 성공 후 첫 조회에서 최신 정보가 보이는가? |

## 4. 코드 리뷰 체크리스트

변경한 기능에 해당하는 항목을 확인한다. Java 주석과 SQL 작성 방식은 [저장소 코드 작성 기준](../../AGENTS.md)을 따른다.

- [ ] 새 서비스는 `ServerMain`에서 생성하고, 필요한 처리기에 생성자로 전달했는가?
- [ ] 요청 처리기, 서비스, DAO의 책임이 나뉘고 같은 응답의 조립 코드가 한 곳에 있는가?
- [ ] 회원 전용 요청은 서버에서 세션과 소유권을 확인하고 관리자 요청은 현재 권한을 검사하는가?
- [ ] 함께 저장할 변경이 같은 연결을 사용하고, 일부만 처리된 경우에도 전체를 되돌리는가?
- [ ] 응답이 유실돼 재요청해도 예매가 중복되거나 이미 해제된 좌석을 다시 변경하지 않는가?
- [ ] 명령, 필드 순서, 오류 코드에 변경이 있다면 클라이언트와 서버의 약속 및 관련 검사를 함께 확인했는가?
- [ ] 변경한 동작의 정상·거절·예외 사례를 검사하고 실행하지 못한 항목을 기록했는가?

영화 상세 캐시는 [MovieServiceCheck](../../cinema/src/test/java/cinema/server/movie/MovieServiceCheck.java)로 DB 없이 검사할 수 있다. 예매와 좌석은 [BookingSocketCheck](../../cinema/src/test/java/cinema/server/booking/BookingSocketCheck.java)로 확인한다. 이 검사는 테스트 데이터와 트리거를 생성하므로 전용 `cinema_s7_test` 스키마에서 실행한다.

설계 기준이 바뀌면 [설계 결정 기록](decisions/)에 변경 이유와 대안을 남기고, 이 문서의 적용 기준·예시·체크리스트도 함께 갱신한다.
