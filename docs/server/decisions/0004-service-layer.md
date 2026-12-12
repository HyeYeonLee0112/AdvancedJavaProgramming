# ADR 0004 · 업무 규칙과 처리 순서를 서비스 계층으로 분리한다

| 항목 | 내용 |
| --- | --- |
| 결정일 / 기록일 | 2026-12-12 / 2026-12-12 |
| 상태 | 채택 · 구현 및 통합 검사 완료 |
| 적용 범위 | 영화·회차·좌석 조회, 금액 견적, 좌석 확보·해제, 예매 확정·조회·취소 |
| 비교 기준 | `backend`의 분리 전 `9bbb273`과 후속 정리까지 반영한 `42dba55` |

**소켓 요청을 읽는 코드는 요청 처리기(Handler)에, 업무 판단과 실행 순서는 서비스(Service)에, SQL 실행은 DB 접근 객체(DAO)에 둔다.** 예를 들어 예매 금액이 달라졌을 때 결제를 거절할지는 서비스가 결정한다.

이 문서는 서비스 분리 이후에 작성했다. 실제 구현은 좌석 확보(`99b9ed9`), 예매(`e4f1fb0`), 견적(`4a634f9`), 영화 조회(`dfe87ac`부터 `76efe42`까지) 순서로 진행했다. ADR 번호는 기록 순서를 따른다.

## 왜 이 결정을 내렸나

인증은 이미 `AuthRequestHandler → AuthService → MemberDao`로 구성돼 있었다. 반면 예매 금액에 문제가 생기면 견적 단계에서는 `QuoteRequestHandler`를, 확정 단계에서는 `BookingDao`를 열어야 했다. 같은 요금 계산기를 사용하면서도 계산 시점과 처리 순서를 정하는 코드가 서로 다른 계층에 있었다.

예를 들어 고객이 확인한 금액과 서버가 다시 계산한 금액이 다르다고 하자. 이때는 모의 승인을 요청하기 전에 변경된 금액을 반환해야 한다. 이 순서는 소켓 전송 방식이나 테이블 구조가 바뀌어도 유지해야 하는 예매 규칙이다.

## 어떤 방식을 검토했나

| 방식 | 장점 | 비용 |
| --- | --- | --- |
| 요청 처리기에서 판단 | 입력을 읽고 바로 응답할 수 있다. | 통신 규격을 고칠 때도 업무 조건을 함께 읽어야 한다. |
| DAO에서 판단 | 조회와 변경을 한 파일에서 따라갈 수 있다. | 결제 승인이나 다른 DAO 호출까지 SQL 코드와 섞인다. |
| **서비스에서 판단** | 소켓 없이 업무를 직접 호출할 수 있고, 조건 검사와 저장 순서를 함께 검토할 수 있다. | 클래스와 호출 단계가 늘어난다. 서비스를 거쳐도 실제 판단이 DAO에 남으면 효과가 없다. |

## 네 기능에서 무엇을 옮겼나

| 기능 | 변경 전 | 현재 업무를 판단하는 곳 | 확인할 규칙 |
| --- | --- | --- | --- |
| 영화·회차·좌석 | `MovieRequestHandler`, `ShowtimeDao`, `SeatMapDao` | [MovieService](../../../cinema/src/main/java/cinema/server/movie/MovieService.java) | 이미 시작한 회차는 잔여석이 0개여도 마감으로 표시한다. |
| 금액 견적 | `QuoteRequestHandler` | [QuoteService](../../../cinema/src/main/java/cinema/server/booking/QuoteService.java) | 회차가 없거나 이미 시작했다면 요금을 계산하기 전에 거절한다. |
| 좌석 확보·해제 | `SeatHoldRequestHandler`, `SeatHoldDao` | [SeatHoldService](../../../cinema/src/main/java/cinema/server/booking/SeatHoldService.java) | 회원과 회차를 잠근 뒤 만료 및 점유 상태를 확인하고 좌석 묶음 전체를 처리한다. |
| 예매 확정·조회·취소 | `BookingRequestHandler`, `BookingDao` | [BookingService](../../../cinema/src/main/java/cinema/server/booking/BookingService.java) | 재전송된 결제는 기존 결과부터 확인하고, 신규 결제는 금액이 일치한 뒤에만 승인한다. |

## 코드 비교 · 결제 전에 금액이 바뀌었다면

**변경 전**에는 `BookingDao.createWithinTransaction`에서 다음 순서를 결정했다.

```java
PriceQuote price = calculator.calculate(request.audience(), screening.startsAt());
boolean priceChanged = price.totalAmount() != request.expectedTotalAmount();
if (priceChanged) {
    return CreateBookingResult.priceChanged(price);
}
boolean approved = payments.approve(request.paymentMethod());
```

**변경 후**에도 이 검사 순서는 유지했다. 위치는 [BookingService.createWithinTransaction](../../../cinema/src/main/java/cinema/server/booking/BookingService.java)으로 옮겼다. 승인까지 통과하면 아래처럼 같은 연결로 저장을 요청하고, 실제로 확정된 좌석 수까지 서비스가 확인한다.

```java
long bookingId = BookingDao.insertBooking(connection, memberId, request, bookingNumber, price, now);
BookingDao.insertSeats(connection, bookingId, seats);
int confirmedCount = BookingDao.confirmSeats(connection, request);
boolean incomplete = confirmedCount != seats.size();
if (incomplete) {
    // 저장 중 확보가 만료된 경우 일부만 확정되지 않도록 전체 변경을 취소함
    return CreateBookingResult.seatConflict(request.seatIds());
}
```

[BookingDao.confirmSeats](../../../cinema/src/main/java/cinema/server/booking/BookingDao.java)는 SQL이 변경한 행 수를 반환한다. 두 자리 중 한 자리만 확정되면 서비스는 좌석 충돌을 반환한다. 이 실패 결과를 받은 바깥쪽 `createBooking`은 이번 예매와 좌석 변경을 함께 되돌린다.

## 어떤 점이 개선됐나

| 오류가 나타나는 상황 | 먼저 확인할 곳 | 확인할 내용 |
| --- | --- | --- |
| 예매 요청이 서버에서 잘못 읽힌다. | `BookingRequestHandler`, `BookingProtocol` | 요청 필드 순서와 형식 |
| 금액이 달라졌는데도 승인을 요청한다. | `BookingService.createWithinTransaction` | 금액 비교와 승인 호출 순서 |
| 금액 검사와 승인은 정상인데 좌석 확정 건수가 다르다. | `BookingDao.confirmSeats` | 점유 상태·만료 시각·확보 번호가 SQL 조건과 일치하는지 |

분리 전후 서버 코드를 비교하면 DAO를 직접 사용한 요청 처리기는 **4개에서 0개**로 줄었다. 이 수치는 처리기와 DB 코드 사이의 의존 관계를 센 것이다. 요금 검증과 좌석 충돌 같은 업무 조건은 서비스에 그대로 남아 있다. 실제 장애 분석 시간은 측정하지 않았다.

## 후속 결정과 적용 범위

서비스 계층을 먼저 분리한 뒤 세 가지 세부 규칙을 확정했다.

- [ADR 0001](0001-response-dto-in-service.md)에서 서비스가 화면에 보낼 응답과 그 안의 상세 정보를 조립하도록 정했다.
- [ADR 0002](0002-transaction-manager.md)에서 서비스는 저장 여부를 결정하고 공통 코드는 실제 저장과 복구를 실행하도록 정했다.
- [ADR 0003](0003-service-constructor-injection.md)에서 서버 시작 시 서비스를 생성해 각 요청 처리기에 전달하도록 정했다.

새 기능에서는 [서버 설계 지침](../architecture-guidelines.md)에 따라 기존 서비스에 맞는 업무가 있는지 먼저 확인한다. 요금 계산은 `QuoteCalculator`처럼 별도 계산기에 맡길 수 있다. 요청 형식 자체를 읽을 수 없는 경우에는 처리기가 직접 입력 오류를 응답할 수 있다.

## 어떻게 검증했나

- [BookingSocketCheck](../../../cinema/src/test/java/cinema/server/booking/BookingSocketCheck.java)의 `checkDeclineAndRetry`에서 승인을 거절하도록 설정한 서비스에 잘못된 금액을 먼저 보냈다. 변경된 금액이 먼저 반환됐고, 올바른 금액을 보냈을 때만 결제 거절 결과를 받았다. 두 경우 모두 예매는 생성되지 않았고 좌석 두 개의 임시 확보는 유지됐다.
- 같은 검사에서 동시 좌석 확보, 응답 유실 후 재요청, 취소 중 일부 좌석만 해제됐을 때의 복구를 확인했다.
- [MovieServiceCheck](../../../cinema/src/test/java/cinema/server/movie/MovieServiceCheck.java)에서 같은 영화의 동시 상세 조회가 한 번으로 합쳐지고, 만료 또는 실패 뒤에는 다시 조회되는 것을 확인했다.
