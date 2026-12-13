# S15 회차별 예매 현황 · S16 통계

S15 회차별 예매 현황과 S16 전체·영화별 통계는 `SocketAdminClient`로 실제 서버에서 조회합니다. 두 화면 모두 서버 없이 개발할 때는 `MockAdminClient`를 사용합니다.

| 메서드 | 응답 | 호출 시점 |
| --- | --- | --- |
| `listMovies(token)` | `AdminMovieListResult` | 관리자 영화 선택 목록을 열 때 |
| `listScreenings(token, day)` | `ScreeningResult` | 관람일을 바꾸고 선택 영화의 회차를 찾을 때 |
| `getScreeningBookingStatus(token, screeningId)` | `ScreeningStatusResult` | 시간표 카드 본문을 누르거나 회차를 바꿀 때 |
| `getBookingStats(token)` | `BookingStatsResult` | 통계 탭을 열거나 새로고침할 때 |

## 화면 시안에서 확인할 위치

HTML 와이어프레임 v1.6에 예제 클라이언트의 조회 결과를 넣은 캡처입니다. 날짜는 캡처 당시의 한국 날짜이며, 실행할 때는 오늘과 내일을 선택합니다.

| 화면 | 번호별 연결 위치 |
| --- | --- |
| [듄 1관](images/client-screens/s15-overview.png) · [같은 시간의 2관](images/client-screens/s15-second-hall.png) | ① 시간표 복귀 ② 영화 ③ 관람일 ④ 회차 번호 ⑤ 확정·전체·잔여 ⑥ 유형별 인원 ⑦ 좌석별 상태 ⑧ 범례 |
| [다음 날 회차 없음](images/client-screens/s15-empty.png) | ① 날짜 변경 ② 회차 선택 해제 ③ 이전 좌석도를 지우고 빈 결과 표시 |
| [전체·영화별 통계](images/client-screens/s16-overview.png) | ① 통계 조회 ② 누적 관객 ③ 확정 건수 ④ 확정 인원 ⑤ 취소 건수 ⑥ 영화별 집계 ⑦ 영화 목록의 상태를 영화 번호로 연결 |

## 서버 없이 확인하기

`cinema/src/main/java/cinema/client/transport/MockAdminClient.java`

영화 목록, 시간표, 현황, 통계에 같은 예시 데이터를 제공함. 영화·회차 등록과 변경·삭제는 `ACCESS_DENIED`를 반환함.

예제 클라이언트는 생성한 날의 한국 시각 18시를 기준으로 합니다. `MockAdminClient.ADMIN_TOKEN`은 예제 전용이며 실제 서버 인증에 사용할 수 없습니다.

```java
import cinema.client.transport.AdminClient;
import cinema.client.transport.MockAdminClient;
import java.time.LocalDate;
import java.time.ZoneId;

// 화면 담당자가 별도 실행 클래스에서 호출 흐름을 확인함
public class AdminReportExample {
    // 같은 회차 번호로 시간표와 좌석도를 연결하고 전체 통계를 한 번 조회함
    public static void main(String[] args) {
        AdminClient api = new MockAdminClient();
        String token = MockAdminClient.ADMIN_TOKEN;
        LocalDate day = LocalDate.now(ZoneId.of("Asia/Seoul"));
        var schedule = api.listScreenings(token, day);
        boolean loaded = schedule.success();
        if (!loaded) {
            System.out.println(schedule.errorCode());
            return;
        }
        for (var card : schedule.cards()) {
            var result = api.getScreeningBookingStatus(token, card.screeningId());
            boolean found = result.success();
            if (found) {
                var s = result.status();
                System.out.println(s.title() + " " + s.hall() + " 잔여 " + s.remaining());
            } else {
                System.out.println(result.errorCode());
            }
        }
        var stats = api.getBookingStats(token);
        System.out.println(stats.success() ? stats.total() : stats.errorCode());
    }
}
```

## S15 회차 선택과 좌석도

`cinema/src/main/java/cinema/dto/admin/ScreeningStatusResult.java`

한 회차의 영화·관·시간, 유형별 확정 인원과 좌석 상태를 전달함.

- 영화 선택 시 `schedule.cards()`에서 `movieId()`가 일치하는 카드만 표시합니다. 실제 화면에서는 선택한 카드 한 건의 `screeningId()`로 조회합니다. 화면에서 관리하는 날짜와 보기 모드를 유지하면 시간표로 돌아갈 때 복원할 수 있습니다.
- 성공 시 `result.status()`에서 `title()`, `hall()`, `start()`, `end()`를 읽습니다. 종료일이 시작일보다 늦으면 익일로 표시합니다.
- `confirmed()`의 `general()`, `youth()`, `senior()`, `preferential()`, `total()`로 확정 인원을 표시합니다. 한 예매의 1~6명 제한을 확인하는 `isValid()`는 회차 합계에 적용하지 않습니다.
- `seats()`의 각 좌석에서 `seatName()`과 `status()`를 읽습니다. 확정은 `CONFIRMED`, 임시 확보는 `HELD`, 빈자리는 `AVAILABLE`입니다. `totalSeats()`는 전체, `remaining()`은 빈자리 수입니다.

| 예제 관람일 | 회차 번호 | 상영 정보 | 확정·확보·잔여 |
| --- | --- | --- | --- |
| 오늘 | 101 | 듄 19시 1관 | 일반 2명·청소년 1명 A1~A3 확정, A4·A5 확보, 43석 남음 |
| 오늘 | 102 | 듄 19시 2관 | 확정·확보 없음, 48석 남음 |
| 어제 | 103 | 라라랜드 23시 30분 2관, 익일 01시 38분 종료 | 경로·우대 각 1명 확정, 46석 남음 |
| 그 외 날짜 | 없음 | 빈 시간표 조회 성공 | 이전 선택과 좌석도를 비움 |

## S16 전체 카드와 영화별 표

`cinema/src/main/java/cinema/dto/admin/BookingStatsResult.java`

영화별 집계 목록을 보관하고 같은 목록의 합계를 계산함.

통계 탭을 열거나 새로고침할 때 `SocketAdminClient`에서 `getBookingStats(login.sessionToken())`을 한 번 호출합니다. 관리자 로그인 토큰만 필요하며 S15에서 선택한 회차와 관람일은 보내지 않습니다.

성공 시 `result.movies()`에서 각 영화의 `movieId()`, `title()`, `counts()`를 읽습니다. 누적 관객 내림차순이며 동률은 영화 번호 오름차순입니다. 종영작과 실적 0인 영화도 포함합니다. 상단에는 같은 응답의 `result.total()`을 사용합니다.

| 값 | 기준 | 예제 합계 |
| --- | --- | --- |
| `audience()` | 종료 시각에 도달한 회차의 확정 인원. 현재 개봉일·종영일로 과거 실적을 다시 거르지 않음 | 2명 |
| `activeBookings()` | 예정 회차를 포함한 확정 예매 | 2건 |
| `activePeople()` | 확정 예매의 관람 유형별 인원 합 | 5명 |
| `cancellations()` | 취소된 예매 | 1건 |

## S15 실제 서버 연결과 검사

`cinema/src/main/java/cinema/client/transport/SocketAdminClient.java`

관리자 로그인에서 발급한 세션 토큰과 선택한 회차 번호를 서버에 보내고 인원과 좌석도를 함께 반환함.

S14까지 적용한 DB에서 변경된 `ServerMain`을 실행합니다. S15 전용 SQL 설치는 없습니다. 관리자 로그인 후 영화·편성·현황 모두 같은 서버에서 조회합니다. 예제의 토큰과 고정 회차 번호는 사용하지 않습니다.

```java
// 로그인과 회차 선택을 마친 뒤 선택한 카드의 번호로 현황을 조회함
AdminClient api = new SocketAdminClient();
var result = api.getScreeningBookingStatus(login.sessionToken(), card.screeningId());
boolean loaded = result.success();
if (loaded) {
    var status = result.status();
    System.out.println(status.hall() + " 잔여 " + status.remaining());
} else {
    System.out.println(result.errorCode());
}
```

서버는 `ADMIN_GET_SCREENING_BOOKING_STATUS` 요청마다 관리자 권한을 다시 확인합니다. 상영을 마쳤거나 종영한 영화의 회차도 조회할 수 있습니다. 편성에서 제외한 회차는 조회할 수 없습니다. 현황 조회는 고객의 판매 가능 여부를 변경하지 않습니다.

`cinema/src/test/java/cinema/server/admin/ScreeningStatusSocketCheck.java`

선택한 회차의 좌석 순서와 인원, 잔여석, 로그아웃 후 접근 거절을 확인함.

1. 별도 테스트 DB를 연결한 서버에서 관리자 계정과 편성된 회차를 준비합니다.
2. Eclipse의 Run Configurations → Environment에 테스트 관리자 `S13_EMAIL`, `S13_PASSWORD`와 실제 회차 번호 `SCREENING_ID`를 지정합니다.
3. Run As → Java Application으로 실행합니다. 인원과 잔여석 출력 뒤 `PASS S15`가 나오면 성공입니다. 검사는 예매 데이터를 바꾸지 않습니다.

## S16 실제 서버 검사

`cinema/src/test/java/cinema/server/admin/BookingStatsSocketCheck.java`

같은 관리자 계정으로 일반 로그인과 관리자 로그인을 각각 수행합니다. 일반 로그인 토큰으로는 영화 관리·편성·회차 현황·통계 조회가 모두 거절되고, 관리자 로그인 토큰으로는 통계 조회가 성공하는지 검사합니다. 영화별 정렬과 전체 합계, 로그아웃 후 접근 차단도 확인합니다.

1. 별도 테스트 DB에 연결한 `ServerMain`을 실행합니다. Eclipse의 Run Configurations → Environment에 테스트 관리자 `S13_EMAIL`, `S13_PASSWORD`를 설정합니다.
2. Run As → Java Application으로 실행합니다. 영화별 통계와 전체 합계 뒤에 `PASS S16`이 표시되면 성공입니다.
3. 원본 예매와도 대조하려면 Program arguments에 `--db`를 추가하고 검사 프로그램에 서버와 같은 `CINEMA_DB_URL`, `CINEMA_DB_USER`, `CINEMA_DB_PASSWORD`를 설정합니다. 서버 응답과 원본 조회 사이에 예매나 취소가 발생하면 값이 달라질 수 있으므로 다른 작업이 없는 테스트 DB에서 실행합니다.

`--db`는 예매 원본의 확정 건수·확정 인원·취소 건수를 대조합니다.

누적 관객은 [S16 따라 하기](https://app.notion.com/p/435cadc494e081c98d80db24c857fc17)의 5-2 또는 `cinema.server.admin.BookingStatsHistoryCheck`로 검사합니다. 이 검사는 MySQL의 `CREATE TEMPORARY TABLES` 권한이 필요하며 해당 연결의 임시 테이블만 사용합니다. 자정을 넘긴 회차는 종료 1초 전 0명, 종료 정각 12명, 종영일을 회차 전날로 앞당긴 뒤에도 12명이어야 합니다.

## 오류 처리

영화 관리·상영 편성·예매 현황·통계의 `errorCode()`는 모두 [`AdminErrorCode`](../../cinema/src/main/java/cinema/dto/admin/AdminErrorCode.java)를 반환합니다. 성공하면 `null`이고, 실패하면 `result.errorCode() == AdminErrorCode.ACCESS_DENIED`처럼 비교합니다. 이전의 `AdminMovieErrorCode`와 문자열 비교 코드는 이 방식으로 바꿉니다. 소켓에서 주고받는 오류 이름과 전송 순서는 그대로입니다.

먼저 `success()`를 확인합니다. 실패했을 때 `status()`는 비어 있고 통계의 `movies()`는 빈 목록입니다. 실패 시에는 이전 회차의 좌석도나 0건 통계를 표시하지 않습니다.

| `errorCode()` | 재현 조건과 대응 |
| --- | --- |
| `SESSION_EXPIRED` | 토큰이 없거나 세션이 만료됨. 관리자 로그인 안내 |
| `ACCESS_DENIED` | 일반 로그인으로 발급한 토큰이거나 현재 관리자 권한이 없음. 관리자 로그인과 계정 권한 확인 안내 |
| `INVALID_INPUT` | 회차 번호가 0 이하. 선택값 확인 |
| `SCREENING_NOT_FOUND` | 존재하지 않거나 편성에서 제외된 회차. 날짜별 목록 재조회 |
| `SERVER_ERROR`, `NETWORK_ERROR`, `REQUEST_TIMEOUT` | 서버 오류·연결 중단·시간 초과 시 다시 조회 안내 |

`cinema/src/test/java/cinema/client/check/AdminReportClientCheck.java`

서버 없이 두 화면의 예제 응답과 권한 거절을 검사함. Eclipse에서 Run As → Java Application으로 실행합니다.

관련 문서 · [S15 따라 하기](https://app.notion.com/p/435cadc494e081f2b6edee4583d7f5ab) · [S16 따라 하기](https://app.notion.com/p/435cadc494e081c98d80db24c857fc17)
