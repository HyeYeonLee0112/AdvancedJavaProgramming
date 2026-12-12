# ADR 0001 · 화면에 보낼 응답 DTO는 서비스에서 만든다

| 항목 | 내용 |
| --- | --- |
| 결정일 | 2026-12-12 |
| 상태 | 채택 · 구현 및 통합 검사 완료 |
| 적용 범위 | 영화 예매 Java 소켓 서버 · 영화·회차·좌석 조회, 예매 확정·내역·취소 |
| 변경 전 기준 | `backend`의 `13db3b5` |
| 변경일 | 2026-12-12 |
| 변경 내용 | 영화·좌석·예매 응답 조립을 서비스로 통일하고 최초 확정과 재조회 결과를 비교하는 검사를 추가했다. |

**서버에서 화면에 보낼 응답 객체(DTO)는 서비스가 만든다.** 예매 직후와 예매 내역에서 같은 표를 보여 줄 때는 두 경로 모두 `BookingService.toDetail`을 사용한다. DB 조회 코드(DAO)는 조회한 값을 전달하고, 요청 처리기(Handler)는 완성된 결과를 소켓으로 보낸다.

## 왜 이 결정을 내렸나

처음에는 인증과 예매의 처리 순서를 비교했다. 인증은 `AuthService`가 비밀번호와 권한을 확인하고 `MemberDao`가 회원 정보를 읽었다. 예매는 `BookingDao`가 SQL 실행부터 금액 재계산, 모의 승인 요청, 저장 여부 결정까지 맡았다.

좌석 확보와 예매 처리를 서비스로 옮긴 뒤 회차 조회를 정리하다가 한 가지 의문이 생겼다.

> `ShowtimeDao`는 왜 `List<ShowtimeRow>`를 반환하는데 `MovieDao`는 여전히 `List<MovieSummary>`를 반환할까? 최종 응답은 어디에서 만들어야 할까?

이 차이가 실제로 어떤 문제를 만드는지 알아보기 위해 예매 상세 객체인 `BookingDetail`을 만드는 위치를 따라갔다. 사용자가 잘못된 표를 받았다는 장애 보고는 없었다. 코드 검토에서 **같은 응답을 변경할 때 확인해야 할 위치가 둘로 나뉜 문제**를 발견했다.

### 변경 전 두 경로 (`13db3b5` 기준)

| 같은 표를 받는 시점 | `BookingDetail`을 만드는 곳 | 서비스가 하는 일 |
| --- | --- | --- |
| 결제 직후 첫 확정 | [BookingService.createWithinTransaction](../../../cinema/src/main/java/cinema/server/booking/BookingService.java) | 방금 확정한 좌석과 금액으로 상세를 만들어 성공 응답에 담는다. |
| 예매 내역에서 다시 조회 | [BookingDao.findStoredBooking](../../../cinema/src/main/java/cinema/server/booking/BookingDao.java) | `getMyBooking`에서 DAO가 만든 상세를 `BookingDetailResult.success(saved.detail())`로 감싼다. |

예를 들어 티켓에 **상영 종료 시각**을 추가한다고 가정해 보자. 시작 시각과 상영시간은 이미 두 경로 모두에 있다. 추가 조회가 필요 없는데도 두 곳의 생성 코드를 찾아야 한다. 한쪽은 자정 이후 날짜를 포함하고 다른 쪽은 시각만 남기면 같은 심야 영화의 표가 다르게 보일 수 있다. 이 사례는 변경 위험을 설명하기 위한 가정이다.

## 어떤 방식을 검토했나

처음에는 조회한 값과 화면에 보낼 값이 같으면 DAO에서 바로 변환했다. 영화 제목과 장르를 조회하는 데 모양이 같은 클래스를 두 개 만들 필요가 없어 코드가 짧았다. 회차처럼 별도 판단이 필요할 때만 서버 내부 조회 객체를 사용했다.

| 검토한 방식 | 장점 | 이 프로젝트에서 감수할 비용 |
| --- | --- | --- |
| 단순 조회는 DAO에서 응답을 직접 생성 | 같은 필드를 다시 복사하는 코드가 적다. | 기능이 커지면서 무엇이 단순 조회인지 매번 판단해야 한다. 같은 응답의 생성 위치도 달라질 수 있다. |
| **서비스에서 응답을 생성** | 응답 필드의 의미와 계산 기준을 한곳에서 확인할 수 있다. | 내부 조회 객체와 변환 코드가 늘어난다. 필드가 같을 때도 두 형태를 관리한다. |

선택을 바꾼 이유는 세 가지였다.

- **변경 범위** — DB 컬럼 이름만 바뀌면 DAO에서 대응한다. 이미 읽은 값으로 표시 방식을 바꿀 때는 서비스의 변환 코드와 통신 규격을 확인한다. 새 데이터가 필요하면 조회 SQL도 변경한다.
- **재사용** — 같은 영화라도 고객에게는 예매 가능 여부, 관리자에게는 개봉 예정·상영 중·종영 상태가 필요하다. 필요한 원본 값이 같으면 조회 결과를 재사용하고 각 서비스가 전달할 정보를 고를 수 있다.
- **검증** — 회차 시작 여부와 좌석 수만으로 마감·매진 규칙을 설명할 수 있다. 이 판단을 DB 결과를 읽는 코드에서 꺼내면 SQL을 바꾸지 않고도 규칙을 검토할 수 있다.

한 가지 더 배웠다. **최종 응답을 서비스에서 감싸는 것만으로는 생성 위치가 통일되지 않는다.** 그 안에 들어가는 예매 상세나 회차 한 건을 누가 조립하는지도 확인해야 한다.

## 각 계층은 어디까지 책임지나

이 문서에서 **응답 DTO**는 서버와 Swing 클라이언트가 주고받기로 약속한 데이터 형식이다. **Row**는 서버 안에서 조회 결과를 전달하는 객체를 가리킨다. 둘 다 값을 전달하며, Java의 `record`로 작성할 수 있다. 구분 기준은 어떤 변경에 영향을 받는지다.

| 역할 | 맡는 일 | 회차 조회 예시 |
| --- | --- | --- |
| DAO | SQL을 실행하고 조회한 사실을 내부 객체나 기본값으로 반환한다. | 회차 번호, 시작 여부, 전체 좌석 수, 점유 좌석 수를 `ShowtimeRow`에 담는다. |
| Service | 업무 규칙을 적용하고 고객에게 전달할 항목과 성공·실패 결과를 구성한다. | 잔여석과 상태를 결정해 `ShowtimeSummary`를 만들고 목록을 `ShowtimeListResult`에 담는다. |
| Handler | 요청을 읽고 서비스의 결과를 소켓 규격에 맞춰 보낸다. | 성공 여부를 쓴 뒤 목록 크기와 각 회차 또는 오류 코드를 보낸다. |

### 이 규칙을 어디까지 적용할까?

- **응답에 포함되는 객체**도 서비스가 조립한다. 여러 경로에 같은 변환이 있으면 서비스 내부의 공통 메서드부터 사용한다.
- **공통 값 객체**는 의미가 같으면 재사용한다. 예를 들어 `AudienceCounts`는 관람 유형별 인원을 나타낸다. `QuoteCalculator`는 요금을 계산해 `PriceQuote`를 만들 수 있고, `QuoteService`가 이를 `QuoteResult`에 담는다. 같은 값을 복사하는 클래스는 일괄 추가하지 않는다.
- **요청 형식을 읽을 수 없을 때**는 Handler가 입력 오류를 응답할 수 있다. 읽을 수 있는 요청의 유효성이나 예매 가능 여부는 서비스가 판단한다.
- **클라이언트에서 응답을 복원하는 코드**는 유지한다. 서버가 DTO 객체를 그대로 전송하지 않고 약속한 순서대로 값을 쓰므로, 클라이언트도 읽은 값으로 객체를 만든다.

## 코드에서 어떻게 읽나

이전 `ShowtimeDao.readSummary`는 조회한 행을 읽으면서 회차 상태까지 결정했다. 저장소 루트에서 아래 명령으로 변경 전 코드를 확인할 수 있다.

```bash
git show 4a634f9:cinema/src/main/java/cinema/server/movie/ShowtimeDao.java
```

작업본에서는 아래 두 단계로 분리했다.

`cinema/src/main/java/cinema/server/movie/ShowtimeDao.java`

회차와 좌석 집계값을 읽고 서버 내부에서 사용하는 조회 결과를 반환함.

```java
// 전체 좌석과 점유 좌석을 구분해 서비스에 전달함
record ShowtimeRow(
        long showtimeId, long movieId, String title, String auditoriumName,
        LocalDateTime startsAt, LocalDateTime endsAt, boolean started, int totalSeats, int occupiedSeats
) {}
```

`cinema/src/main/java/cinema/server/movie/MovieService.java`

회차 한 건의 잔여석과 예매 상태를 판단하고 화면에 전달할 요약을 생성함.

```java
// 이미 시작한 회차는 잔여석과 관계없이 마감하고 시작 전에는 매진 여부를 구분함
private static ShowtimeSummary toSummary(ShowtimeDao.ShowtimeRow row) {
    int remaining = row.totalSeats() - row.occupiedSeats();
    boolean started = row.started();
    boolean soldOut = remaining == 0;
    ShowtimeStatus status = ShowtimeStatus.AVAILABLE;
    if (started) {
        status = ShowtimeStatus.CLOSED;
    } else if (soldOut) {
        status = ShowtimeStatus.SOLD_OUT;
    }
    return new ShowtimeSummary(row.showtimeId(), row.movieId(), row.title(), row.auditoriumName(),
            row.startsAt(), row.endsAt(), row.totalSeats(), remaining, status);
}
```

같은 48석 상영관이라도 **이미 시작했는지**를 먼저 확인한다.

| 상영 시작 | 점유 좌석 | 남은 좌석 | 서비스가 결정한 상태 |
| --- | ---: | ---: | --- |
| 전 | 46 | 2 | `AVAILABLE` · 예매 가능 |
| 전 | 48 | 0 | `SOLD_OUT` · 매진 |
| 후 | 48 | 0 | `CLOSED` · 마감 |

마지막 두 행은 잔여석이 똑같다. 검사 순서를 바꾸면 이미 시작한 회차가 매진으로 표시될 수 있다. 이 순서가 서비스에서 관리할 업무 규칙이다.

## 변경 후 응답을 만드는 위치

| 기능 | DAO가 서비스에 전달하는 값 | 서비스가 만드는 응답 |
| --- | --- | --- |
| 영화 목록·상세 | `MovieRow`, `DetailRow` | [MovieService](../../../cinema/src/main/java/cinema/server/movie/MovieService.java)의 `toSummary`로 목록과 상세의 영화 정보를 통일했다. `loadDetail`이 만든 `MovieDetail`을 캐시에서 공유한다. |
| 회차 | `ShowtimeRow` | `MovieService`에서 잔여석을 계산하고 `ShowtimeSummary`를 만든다. |
| 좌석 | 상영 시작 여부와 `SeatRow` 목록 | `MovieService`에서 마감된 회차를 걸러낸 뒤 좌석 배치 순서대로 `SeatInfo`를 만든다. 좌석 상태는 요청할 때마다 DB에서 읽는다. |
| 예매 목록 | 예매 정보와 좌석을 묶은 `BookingRow` 목록 | [BookingService](../../../cinema/src/main/java/cinema/server/booking/BookingService.java)의 `toSummary`에서 `BookedSeat`와 `BookingSummary`를 만든다. |
| 최초 확정·재요청·결제 결과 복구·상세·취소 | 저장된 예매는 `SavedBooking`으로 조회한다. 최초 확정 시에는 서비스가 방금 저장한 값으로 같은 구조를 채운다. | `BookingService.toDetail`이 `toSummary`를 호출해 같은 형식의 `BookingDetail`을 만든다. 최초 확정 때 추가 조회를 하지 않으며, 재조회할 때는 저장된 금액을 그대로 사용한다. |

### 예외를 구분하는 방법

`BookingDao`가 저장된 인원과 금액을 `AudienceCounts`, `PriceQuote`로 읽고 `QuoteCalculator`가 요금을 `PriceQuote`로 계산하는 코드는 유지했다. 이 값들은 좌석 검증과 결제 금액 비교에도 사용한다. 요청 형식을 읽지 못한 경우에만 요청 처리기가 입력 오류를 직접 응답한다.

## 결정에 따른 비용과 변경 기준

같은 필드라도 DB 조회용 객체와 화면 응답용 객체를 따로 관리하므로 변환 코드가 늘었다. 그 대신 좌석 표시 방식처럼 기존 데이터로 처리할 수 있는 변경은 서비스의 공통 변환 메서드 한 곳에서 검토할 수 있다. 새 데이터가 필요할 때는 조회 열과 내부 조회 객체도 함께 변경한다.

## 어떻게 검증했나

- [영화 서비스 검사](../../../cinema/src/test/java/cinema/server/movie/MovieServiceCheck.java)에서 같은 영화의 동시 조회가 한 번만 실행되고, 개별 갱신·만료·실패 뒤에 다시 조회되는 것을 확인했다.
- [소켓·MySQL 통합 검사](../../../cinema/src/test/java/cinema/server/booking/BookingSocketCheck.java)에서 영화 목록과 상세의 기본 정보가 같고, 좌석 순서를 유지하면서 빈 좌석 → 임시 확보 → 확정으로 상태가 바뀌는 것을 확인했다.
- 결제수단 네 가지 모두 최초 확정과 재조회 결과 전체가 일치했다. 응답 유실 뒤 재요청, 취소 후 좌석·금액 보존, 일부 저장·해제 실패 시 복구 검사도 통과했다.

## 참고한 설계 자료

- [Martin Fowler · Service Layer](https://martinfowler.com/eaaCatalog/serviceLayer.html) — 서비스가 요청 처리 순서와 트랜잭션, 응답을 조정하는 이유를 설명한다.
- [Martin Fowler · Data Transfer Object](https://martinfowler.com/eaaCatalog/dataTransferObject.html) — 서버 내부 데이터와 전송 객체 사이에 변환 책임을 둘 수 있음을 설명한다.
- [Spring Data JPA · Class-based Projections](https://docs.spring.io/spring-data/jpa/reference/repositories/projections.html) — 필요한 필드만 DTO로 직접 조회하는 설계도 지원한다. 이 프로젝트는 JDBC를 사용하며, 응답 생성 위치는 팀의 작업 방식에 맞춰 선택했다.
