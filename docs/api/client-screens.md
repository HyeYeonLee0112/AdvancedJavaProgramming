# 영화 예매 클라이언트 화면과 Java 인터페이스

HTML 와이어프레임의 11개 화면을 Swing으로 옮길 때 필요한 Java 호출과 MySQL 처리를 화면별로 정리했다. 각 캡처의 번호로 버튼을 찾고, 바로 아래 표에서 호출할 메서드와 읽거나 쓸 데이터를 확인할 수 있다.

| 기준 | 적용 방식 |
| --- | --- |
| 화면과 버튼 흐름 | [영화 예매 시스템 PRD v1.0](https://docs.google.com/document/d/1yQIgJ5Y3EcgWB8MWLOHYfoYj5jfqNnHRqapfP1towU4)의 동작 기준과 `영화예매_와이어프레임.html`의 화면 배치를 따름 |
| 구현 환경 | Eclipse, Java 21, Swing·FlatLaf, Java 소켓 서버, MySQL |
| 현재 연결된 기능 | `AuthClient.signUp(...)`과 `login(...)`은 소켓에 연결됨. `ClientMain`은 인증 화면과 로그인 성공 알림까지 표시함. `SocketMovieClient`로 영화 목록과 상세를 MySQL에서 조회할 수 있고, 별도 Swing 예제에 연결됨. 실제 앱 홈 화면 연결은 예정임 |
| 구현 예정 규격 | 영화 정렬에 필요한 응답 필드, 회차·좌석·예매 호출, 가입 직후 로그인과 화면 복귀, 로그아웃을 아래 규격으로 연결함 |
| 시연 도구 | HTML의 팀 검토 메모, 검토 파일 가져오기·내보내기, 시연 예매 초기화·전체 기록은 팀 검토용임. 고객 화면 범위에서는 본인 예매만 조회함 |

관련 문서 [회원가입·로그인 규격](auth.md) · [프로젝트 구성](../architecture.md) · [MVP와 담당 이슈](../roadmap.md)

## 화면 흐름

```mermaid
flowchart TD
    home["홈"] --> movies["영화 목록"]
    home --> detail["영화별 회차 선택"]
    home --> quick["빠른예매"]
    movies --> detail
    quick --> seats["인원·좌석"]
    detail --> seats
    seats --> confirm["예매 내용 확인"]
    confirm -->|로그인 상태| payment["모의 결제"]
    confirm -->|미로그인| login["로그인"]
    login -->|가입하기| signup["회원가입"]
    login --> authenticated["인증 성공"]
    signup -->|가입 후 자동 로그인| authenticated
    authenticated -->|예매 이어가기| payment
    authenticated -->|내역으로 복귀| history["예매 내역"]
    authenticated -->|일반 로그인| home
    payment -->|서버 확정| complete["예매 완료"]
    complete --> history
    history -->|미로그인| login
```

공통 메뉴의 **홈**은 영화 탐색을 시작하는 화면, **영화**는 제목 검색과 필터를 쓰는 화면, **예매**는 날짜 기준으로 여러 영화의 회차를 비교하는 화면이다. **상단 검색**은 영화 목록으로 이동해 검색 입력칸에 초점을 두고, 로그인 전에는 로그인·회원가입 메뉴, 로그인 후에는 표시 이름·로그아웃 메뉴를 보여준다. 예매 단계 표시는 회차 선택부터 모의 결제까지만 표시한다.

공통 Swing 창의 `CardLayout`에서 화면을 전환한다. 화면은 `SwingWorker`에서 소켓 호출을 하고, 응답을 받을 때까지 제출 버튼을 비활성화한다. **회원 정보**는 `memberId`, `displayName`, `sessionToken`을 앱 메모리에 보관하고, **현재 예매 선택**은 영화·관람일·회차·인원·좌석·복귀 화면을 앱 메모리에 보관한다. 소켓에 보낼 데이터는 연결 코드가 만들고 화면은 응답을 표시한다.

## 화면별 기능과 호출

캡처의 **(번호)**는 바로 아래 기능 표의 같은 번호와 대응한다. 여러 영화 카드나 좌석에 같은 동작이 반복될 때는 대표 위치에 표시했다. 그림은 HTML 시안을 바탕으로 캡처했고, 영화 정렬과 회원가입 입력 안내에는 PRD 동작을 반영했다.

각 화면의 **MySQL 연결**은 패널의 호출이 서버에서 어떤 데이터를 사용하는지 보여 준다. 패널은 Java 인터페이스를 호출하고, 서버가 조금 뒤에 설명할 공통 테이블을 읽거나 쓴다. 검색어와 선택 중인 좌석처럼 확정 전 화면에서만 쓰는 값은 앱 메모리에 보관한다.

### 1. 홈

![홈 화면의 대표 영화, 빠른예매 입력과 공통 메뉴에 기능 번호를 붙인 캡처](images/client-screens/01-home.png)

| 표시 | 기능 | 기능 설명 | Java 인터페이스·화면 상태 |
| --- | --- | --- | --- |
| (1) | 대표 영화 소개 | 포스터 또는 배경, 제목, 관람등급, 장르, 상영시간, 줄거리를 표시함. | 영화 목록을 재사용함. `MovieClient.listMovies()` · 소개에 필요한 상세는 `getMovie(movieId)` |
| (2) | 대표 영화 예매 버튼 | 대표 영화가 선택된 상태로 영화별 회차 화면을 엶. | 화면 전환 · 대표 `movieId` 전달 |
| (3) | 대표 영화 정보 버튼 | 같은 영화 상세정보 창을 엶. | `MovieClient.getMovie(movieId)` |
| (4) | 빠른예매 영화 선택 | 상영작 목록에서 영화 한 편을 고름. | 화면 상태 · `movieId` |
| (5) | 빠른예매 관람일 선택 | 오늘·내일·모레 중 고름. 첫 화면은 오늘이 기본임. | 화면 상태 · `LocalDate date` |
| (6) | 빠른예매 시간대 선택 | 전체·오전·오후·저녁·심야 중 고름. MVP 2에서 붙임. | 화면 상태 · `TimeBand` |
| (7) | 상영시간 조회 버튼 | 입력한 영화·날짜·시간대를 영화별 회차 화면에 넘김. | 회차 화면에서 `MovieClient.listShowtimes(ShowtimeQuery)` |
| (8) | 전체 영화 보기 | 제목 검색과 필터가 있는 영화 목록을 엶. | 화면 전환 · 기존 영화 목록 재사용 |
| (9) | 현재 상영작 카드 | 듄, 극장판 치이카와: 인어 섬의 비밀, 폴2: 데드포인트, 최종면접, 라라랜드를 기본순으로 표시함. 카드마다 상세·예매 버튼을 둠. | `MovieClient.listMovies()` · `getMovie(movieId)` · 회차 화면 전환 |
| (10) | 영화 예매 버튼 | 날짜를 기준으로 여러 영화의 회차를 볼 수 있는 빠른예매 화면을 엶. | 빠른예매에서 `listShowtimes(ShowtimeQuery)` · `movieId=null` |
| (11) | 예매 내역 버튼 | 본인 예매 내역으로 이동함. 미로그인 상태면 로그인 진입을 보여줌. | 로그인 상태에 따라 `BookingClient.listMyBookings(sessionToken)` |
| (12) | 홈·영화·예매 공통 메뉴 | 홈은 탐색 시작, 영화는 목록·검색, 예매는 여러 영화의 빠른예매를 엶. | `CardLayout` 화면 전환 |
| (13) | 상단 검색 버튼 | 영화 목록을 열고 제목 검색 입력칸에 초점을 둠. | 화면 전환 · 검색 입력 포커스 |
| (14) | 상단 예매 내역 | (11)과 같은 예매 내역 화면으로 이동함. | 로그인 상태에 따라 `listMyBookings(sessionToken)` |
| (15) | 상단 회원 메뉴 | 미로그인 상태면 로그인·회원가입을 열 수 있음. 로그인 후 표시 이름과 로그아웃을 보여줌. | 화면 전환 · 회원 상태 · 서버 연결 시 `AuthClient.logout(sessionToken)` |

**MySQL 연결**

- 홈에 들어오면 서버가 `movies`에서 상영 중인 영화를 영화 ID 오름차순으로 읽는다. 대표 영화의 배경·줄거리는 같은 테이블의 상세 조회로 받고, 상영작 목록은 카드와 빠른예매 선택칸에 함께 쓴다.
- 홈에서 회차·예매 내역으로 이동하면 목적지 패널의 조회를 실행한다. 홈의 드롭다운 값이나 이동 버튼 클릭은 앱 메모리에서 처리한다.

### 2. 영화 목록과 상세정보 창

![영화 목록에서 제목 검색, 장르·등급 필터, 개봉일순 정렬과 카드 버튼에 번호를 붙인 캡처](images/client-screens/02-movies.png)

| 표시 | 기능 | 기능 설명 | Java 인터페이스·화면 상태 |
| --- | --- | --- | --- |
| (1) | 영화 제목 입력 | 제목·영문 제목·검색 별칭을 비교해 입력하는 동안 목록과 건수를 갱신함. 공백과 영문 대소문자 차이는 무시함. | 로드한 목록을 화면에서 필터링 · `String query` |
| (2) | 검색 버튼 | 입력값을 적용해 목록과 건수를 갱신함. Enter에도 같은 동작을 연결함. | 화면의 검색 결과 갱신 |
| (3) | 장르 필터 | 전체 또는 선택 장르로 좁힘. 제목·관람등급 조건과 함께 적용함. | 화면 상태 · 선택 장르 |
| (4) | 관람등급 필터 | 전체 또는 선택 관람등급으로 좁힘. | 화면 상태 · 선택 관람등급 |
| (5) | 초기화 버튼 | 검색어·장르·관람등급과 정렬을 기본값으로 돌리고 검색 입력칸에 초점을 둠. | 화면 상태 초기화 · `MovieSort.DEFAULT` |
| (6) | 검색 건수와 영화 카드 | 포스터·제목·장르·등급·상영시간과 일치 건수를 표시함. 결과가 비면 안내와 초기화 버튼을 보여줌. | 초기 목록은 `MovieClient.listMovies()` · 이후 화면에서 필터링 |
| (7) | 상세정보 버튼 | 선택한 영화의 상세정보 창을 엶. | `MovieClient.getMovie(movieId)` |
| (8) | 예매 버튼 | 선택한 영화로 영화별 회차 화면을 엶. | 화면 전환 · `movieId` 전달 |
| (12) | 정렬 메뉴 | 기본순·개봉일순·누적관객순·평점순 중 고름. 검색어·장르·관람등급을 유지함. 기본순 외에는 카드에 선택한 기준의 값을 표시함. | 로드한 `MovieSummary` 목록 정렬 · 화면 상태 `MovieSort` |

**영화 상세정보 창**

![영화 상세정보 창의 작품 설명, 닫기, 예매 버튼에 번호를 붙인 캡처](images/client-screens/02-movie-details.png)

| 표시 | 기능 | 기능 설명 | Java 인터페이스·화면 상태 |
| --- | --- | --- | --- |
| (9) | 영화 상세정보 | 포스터·영문명 또는 개봉일·장르·등급·상영시간·줄거리를 표시함. 공식 링크가 있으면 열 수 있게 함. | `MovieDetail` · 공식 정보 링크 |
| (10) | 닫기 버튼 | 상세정보 창을 닫고 영화 목록의 검색 상태를 유지함. | 화면 내부 · 상세 창 닫기 |
| (11) | 이 영화 예매하기 | 상세 창을 닫고 현재 영화의 회차 화면을 엶. | 화면 전환 · `movieId` 전달 |

**MySQL 연결**

- `listMovies()`는 `movies.is_showing`으로 상영작을 골라 `id` 오름차순으로 읽는다. `getMovie(movieId)`는 같은 테이블에서 선택한 영화의 상세 행을 읽는다.
- 개봉일은 기존 `release_date`를 사용한다. 누적관객 수와 평점은 `movies.audience_count`, `movies.score`에서 읽도록 확장한다. 네 가지 정렬에 필요한 값을 목록에서 한 번 받고, 검색·필터·정렬 변경은 Swing에서 처리한다.

### 3. 빠른예매

![빠른예매 화면의 관람일, 시간대, 회차 목록과 좌석 선택 버튼에 번호를 붙인 캡처](images/client-screens/03-quick-booking.png)

| 표시 | 기능 | 기능 설명 | Java 인터페이스·화면 상태 |
| --- | --- | --- | --- |
| (1) | 관람일 선택 | 오늘·내일·모레 중 고르면 여러 영화의 회차를 다시 보여줌. 날짜 변경 시 회차와 좌석 선택을 해제함. | `MovieClient.listShowtimes(ShowtimeQuery)` · `movieId=null` |
| (2) | 시간대 필터 | MVP 2에서 전체·오전·오후·저녁·심야로 조회함. 기존 회차가 새 필터에 없으면 회차·좌석을 해제함. | `ShowtimeQuery.timeBand` |
| (3) | 일정·회차 목록 | 영화별 시작 시각, 상영관, 잔여 좌석과 건수를 표시함. 조회 결과가 비면 안내함. 시작한 회차·매진 회차는 비활성화하고 익일 종료 표시는 MVP 2에서 적용함. | `List<ShowtimeSummary>` · 회차 상태 `CLOSED` 또는 `SOLD_OUT` |
| (4) | 영화 정보 버튼 | 해당 회차의 영화 상세정보 창을 엶. | `MovieClient.getMovie(movieId)` |
| (5) | 회차 버튼 | 잔여 좌석이 있고 시작하지 않은 회차를 선택함. 다른 회차를 고르면 이전 좌석을 해제함. | 화면 상태 · 선택한 `showtimeId` |
| (6) | 선택 내역 | 선택한 영화·관람일·상영시간·상영관을 요약함. | 선택한 `ShowtimeSummary` |
| (7) | 좌석 선택 버튼 | 회차를 선택한 뒤 좌석 화면을 엶. | 좌석 화면에서 `MovieClient.getSeatMap(showtimeId)` |

**MySQL 연결**

- `listShowtimes(...)`는 관람일에 해당하는 `screenings`를 `movies`와 함께 조회한다. 각 상영관의 전체 좌석은 `seats`, 해당 회차에 이미 점유된 좌석은 `seat_claims`에서 세어 잔여 좌석과 매진 여부를 계산한다.
- 회차 시작 시각은 서버 시계와 비교한다. 회차를 클릭한 뒤 `showtimeId`를 선택 상태에 보관하고 좌석 패널에 전달한다.

### 4. 영화별 회차 선택

![영화별 회차 선택 화면의 영화, 날짜, 시간대, 회차와 선택 요약에 번호를 붙인 캡처](images/client-screens/04-showtimes.png)

| 표시 | 기능 | 기능 설명 | Java 인터페이스·화면 상태 |
| --- | --- | --- | --- |
| (1) | 영화 변경 | 현재 영화의 등급·장르·상영시간을 표시함. 다른 영화로 바꾸면 날짜가 오늘로 돌아가고 회차·좌석 선택을 해제함. | `MovieClient.listShowtimes(ShowtimeQuery)` · 새 `movieId` |
| (2) | 영화 정보 버튼 | 선택한 영화의 상세정보 창을 엶. | `MovieClient.getMovie(movieId)` |
| (3) | 관람일 선택 | 날짜를 바꾸면 선택한 영화의 회차를 다시 조회하고 이전 회차·좌석을 해제함. | `ShowtimeQuery.date` |
| (4) | 상영시간대 필터 | MVP 2에서 적용함. 선택한 회차가 새 조건에 맞으면 유지함. | `ShowtimeQuery.timeBand` |
| (5) | 상영관별 회차 버튼 | 시작 시각과 잔여 좌석을 표시함. 시작한 회차·매진 회차는 막고, 고를 회차가 없으면 안내함. 자정을 넘긴 종료는 MVP 2에서 ‘익일’로 표시함. | `ShowtimeSummary` · 선택한 `showtimeId` |
| (6) | 선택 내역 | 현재 영화·날짜·시간·상영관을 표시함. | 선택한 `ShowtimeSummary` |
| (7) | 좌석 선택 버튼 | 유효한 회차를 고르면 인원·좌석 화면으로 이동함. | 좌석 화면에서 `MovieClient.getSeatMap(showtimeId)` |

**MySQL 연결**

- 빠른예매와 같은 읽기 경로에서 `screenings.movie_id`에 선택한 영화 조건을 더한다. 날짜와 시간대가 바뀌면 같은 조회를 새 조건으로 호출한다. 영화 상세를 열면 `movies`를 별도로 읽는다.

### 5. 인원·좌석 선택

![관람 인원과 좌석 선택 화면의 네 가지 관람 유형, 좌석 격자와 확인 버튼에 번호를 붙인 캡처](images/client-screens/05-seats.png)

| 표시 | 기능 | 기능 설명 | Java 인터페이스·화면 상태 |
| --- | --- | --- | --- |
| (1) | 선택한 상영관·회차 | 상영관, 날짜와 시작 시각을 표시함. 종료 시각의 익일 표시는 MVP 2에서 적용함. | 선택한 `ShowtimeSummary` |
| (2) | 유형별 인원과 합계 | 일반·청소년·경로·우대를 표시함. 처음에는 일반 1명이 기본임. | 화면 상태 · `AudienceCounts` |
| (3) | 인원 −·+ 버튼 | 유형별 0명 이상, 전체 최대 6명으로 조절함. 인원을 줄여 자리가 남으면 초과 선택을 해제함. | 화면에서 `AudienceCounts`와 선택 좌석 갱신 |
| (4) | 좌석 격자 | 시안의 A~F행·1~8열을 표시함. 사용 중인 좌석은 막고 빈 좌석 버튼으로 선택·해제함. | 진입·좌석 갱신 시 `MovieClient.getSeatMap(showtimeId)` · 클릭은 화면 내부 |
| (5) | 좌석 표시 범례 | 선택 가능·선택함·선택 불가를 구분함. | `SeatInfo`의 상태와 현재 선택을 합쳐 표시 |
| (6) | 선택 좌석과 수량 | 선택한 좌석명과 ‘선택 좌석 수 / 인원 수’를 표시함. | 화면 상태 · 좌석 ID 목록 |
| (7) | 선택 내역 | 영화, 회차, 관람 유형과 선택 좌석을 요약함. | 현재 예매 선택 재사용 |
| (8) | 예매 내용 확인 버튼 | 총 1~6명이고 좌석 수가 인원과 같으면 확인 화면으로 이동함. | 화면 전환 · 같은 회차·인원·좌석 전달 |
| (9) | 회차 변경 버튼 | 회차 화면으로 돌아감. 같은 회차를 유지하면 인원과 좌석을 이어서 사용함. | 화면 전환 · 회차가 달라질 때 좌석 선택 해제 |
| (10) | 영화정보 보기 | 좌석 화면에서 현재 영화의 작품 정보를 열어 확인함. | `MovieClient.getMovie(movieId)` |

**MySQL 연결**

- `getSeatMap(showtimeId)`는 `screenings`에서 상영관을 확인하고, `seats`의 좌석 배치와 `seat_claims`의 같은 회차 점유를 읽는다.
- 인원과 체크한 좌석은 앱 메모리에 보관한다. 좌석 점유는 모의 결제가 승인되고 예매 저장이 성공할 때 기록한다.

### 6. 예매 내용 확인

![예매 내용 확인 화면의 티켓 요약, 금액과 좌석 수정·모의 결제 버튼에 번호를 붙인 캡처](images/client-screens/06-confirm.png)

| 표시 | 기능 | 기능 설명 | Java 인터페이스·화면 상태 |
| --- | --- | --- | --- |
| (1) | 예매 내용 요약 | 영화, 날짜·회차, 상영관, 관람 유형과 좌석을 보여줌. | 현재 예매 선택 재사용 |
| (2) | 결제 예정 금액 | 기본 금액, 할인 금액, 결제 예정 금액을 표시함. 인원이나 회차가 달라지면 다시 계산함. | `BookingClient.getQuote(QuoteRequest)` → `PriceQuote` |
| (3) | 좌석 수정 버튼 | 현재 선택을 유지한 채 좌석 화면으로 돌아감. | 화면 전환 |
| (4) | 모의 결제로 이동 | 로그인 상태면 결제 화면을 엶. 미로그인이면 현재 선택과 복귀 목적지를 저장하고 로그인으로 이동함. | 화면 전환 · 로그인 결과로 결제 화면 복귀 |

**MySQL 연결**

- `getQuote(...)`는 `screenings`의 시작 시각을 읽고 서버 요금 규칙으로 계산한다. 예매 내용 확인은 로그인 전에도 가능하다.
- 좌석 수정·로그인 이동에는 기존 선택값을 사용한다. 이 단계에서는 조회와 계산만 한다.

### 7. 모의 결제

![결제 화면의 예매 요약, 수단, 금액, 승인 버튼에 번호를 붙인 캡처](images/client-screens/07-payment.png)

| 표시 | 기능 | 기능 설명 | Java 인터페이스·화면 상태 |
| --- | --- | --- | --- |
| (1) | 예매 정보 | 결제할 영화·회차·상영관·유형별 인원·좌석을 표시함. | 현재 예매 선택 재사용 |
| (2) | 결제수단 선택 | MVP 1은 카드로 시연함. MVP 2에서 무통장입금·삼성페이·카카오페이를 추가함. 처리 중 변경은 막음. | 화면 상태 · `PaymentMethod` |
| (3) | 결제 금액 | 인당 요금, 기본 합계, 할인액, 최종 금액을 표시함. 심야 할인은 MVP 2에서 적용함. 확정 요청의 금액과 서버가 다시 계산한 금액이 달라지면 새 금액을 확인받음. | `BookingClient.getQuote(QuoteRequest)` → `PriceQuote`; `PRICE_CHANGED` → 갱신된 `PriceQuote` |
| (4) | 처리 상태 안내 | 선택한 수단과 대기·처리 중 상태를 표시함. 처리 중에는 중복 제출을 막음. | `SwingWorker`의 진행 상태와 서버 응답 |
| (5) | 모의 결제 버튼 | 서버가 회차·인원·좌석·금액을 확인하고 모의 승인과 저장을 처리함. 성공한 뒤 완료 화면을 엶. | `BookingClient.createBooking(CreateBookingRequest)` → `BookingDetail` |
| (6) | 예매 내용 수정 버튼 | 현재 선택을 가지고 내용 확인으로 돌아감. 처리 중에는 이 버튼을 막음. | 화면 전환 |

**모의 승인 실패 상태**

![결제 승인 실패 안내, 다시 시도, 좌석 다시 선택 버튼에 번호를 붙인 캡처](images/client-screens/07-payment-failed.png)

| 표시 | 기능 | 기능 설명 | Java 인터페이스·화면 상태 |
| --- | --- | --- | --- |
| (7) | 승인 실패 안내 | 실패 원인과 가능한 다음 행동을 표시함. 응답이 끊기면 내역이나 요청 번호로 결과부터 확인함. | `PAYMENT_DECLINED` · `NETWORK_ERROR` · `REQUEST_TIMEOUT` |
| (8) | 모의 결제 다시 시도 | 승인 거절이 확인된 경우 다시 시도할 수 있음. 응답 유실로 동일 요청을 재전송할 때는 MVP 2에서 같은 요청 번호를 사용함. | `createBooking(...)` · MVP 2의 `requestId` |
| (9) | 좌석 다시 선택 | 좌석 충돌이면 최신 좌석을 표시하고 충돌 좌석을 해제함. 이미 시작한 회차라면 회차 화면으로 돌아감. | `SEAT_CONFLICT` → `getSeatMap(showtimeId)` · `SHOWTIME_CLOSED` → 회차 조회 |

응답을 받기 전에 화면을 벗어났더라도 서버에서 이미 확정한 예매는 내역에서 확인할 수 있다. MVP 2에서는 `findBookingAttempt(sessionToken, requestId)`로 해당 요청의 처리 결과를 확인한다.

**화면 연결 순서**

- 결제 화면에 들어가기 전에 `holdSeats(...)`로 확보 번호와 만료 시각을 받는다. 금액은 `getQuote(...)`로 받은 견적을 표시하고, 확정 요청에는 마지막으로 확인한 금액과 새 UUID 요청 번호를 넣는다.
- 확정 응답이 끊기거나 시간 초과가 나면 최초 요청 번호로 결과를 조회한다. `CONFIRMED`면 받은 예매 상세로 완료 화면을 열고, `NOT_CONFIRMED`면 확인을 이어가거나 같은 번호와 내용을 재전송한다.
- `PRICE_CHANGED`이면 응답의 새 견적을 보여 주고 확인받는다. `SEAT_CONFLICT`이면 응답의 좌석 ID로 충돌 위치를 표시하고 좌석을 다시 조회한다.
- 예매가 확정되지 않은 상태에서 결제를 포기하면 `releaseSeatHold(...)`를 호출한다. 확정 응답이 유실된 상태라면 먼저 요청 결과를 확인한다.

**MySQL 연결**

- 서버가 세션, 회차, 상영관 좌석과 현재 점유를 확인하고 최종 요금을 다시 계산한다. 모의 승인이 난 뒤 `bookings`에 예매 정보·상태·금액·수단을, `booking_seats`에 예매 당시의 좌석 표시를, `seat_claims`에 좌석 점유를 한 번에 저장한다.
- `seat_claims`의 `(screening_id, seat_id)`가 중복되거나 저장 일부가 실패하면 전체 변경을 되돌린다. 응답 유실 복구가 들어가는 MVP 2는 `bookings.request_key`로 기존 결과를 찾고 같은 요청 번호의 새 예매 생성을 막는다.

### 8. 예매 완료

![예매 완료 화면의 예매번호, 티켓 내용, 결제 금액과 이동 버튼에 번호를 붙인 캡처](images/client-screens/08-complete.png)

| 표시 | 기능 | 기능 설명 | Java 인터페이스·화면 상태 |
| --- | --- | --- | --- |
| (1) | 완료 안내와 예매번호 | 확정된 예매번호, 영화 제목, 관람등급, 상영시간을 표시함. | `createBooking(...)` 성공 응답의 `BookingDetail` |
| (2) | 티켓의 관람 정보 | 회차 일시, 상영관, 관람 유형과 좌석을 표시함. | `BookingDetail.summary` |
| (3) | 저장된 결제 정보 | 결제수단과 기본·할인·최종 금액을 표시함. 시연 예매임을 안내함. | 확정 때 저장한 `PaymentMethod`와 `PriceQuote` |
| (4) | 예매 내역 보기 | 완료된 예매를 포함한 본인 목록을 엶. | 내역에서 `BookingClient.listMyBookings(sessionToken)` |
| (5) | 다른 영화 예매하기 | 현재 선택을 비우고 영화 목록으로 이동함. | 화면 상태 초기화와 화면 전환 |

**MySQL 연결**

- 완료 패널은 `createBooking(...)` 성공 응답을 사용한다. 저장된 `bookings`와 `booking_seats` 데이터가 응답에 들어 있으므로 같은 예매 번호를 별도로 다시 읽을 필요가 없다. 내역으로 이동하면 다음 패널에서 조회한다.

### 9. 예매 내역·상세·취소 확인 창

![로그인한 사용자의 예매 내역에서 상태 카드와 상세·취소 버튼에 번호를 붙인 캡처](images/client-screens/09-history.png)

| 표시 | 기능 | 기능 설명 | Java 인터페이스·화면 상태 |
| --- | --- | --- | --- |
| (1) | 본인 예매 목록 | 예매번호·영화·회차·좌석과 완료·취소 상태를 최신순으로 표시함. 내역이 비면 영화를 보러 가는 버튼을 표시함. | `BookingClient.listMyBookings(sessionToken)` |
| (2) | 상세 보기 버튼 | 선택한 본인 예매의 티켓을 창에 표시함. | `BookingClient.getMyBooking(sessionToken, bookingNumber)` |
| (3) | 예매 취소 버튼 | 현재 유효한 예매에만 표시하며, 누르면 전체 취소 확인 창을 엶. | 화면 내부 · `bookingNumber` 전달 |

**예매 상세 창**

![예매 상세 창의 현재 상태와 닫기에 번호를 붙인 캡처](images/client-screens/09-booking-details.png)

| 표시 | 기능 | 기능 설명 | Java 인터페이스·화면 상태 |
| --- | --- | --- | --- |
| (4) | 상태와 티켓 정보 | 예매 완료·취소 상태, 영화·회차·좌석·결제수단·저장 금액을 표시함. | `getMyBooking(...)`의 `BookingDetail` |
| (5) | 닫기 버튼 | 상세 창을 닫고 보고 있던 내역으로 돌아감. | 화면 내부 |

**전체 취소 확인 창**

![예매 취소 확인 창의 취소 대상, 돌아가기, 예매 취소 버튼에 번호를 붙인 캡처](images/client-screens/09-cancel.png)

| 표시 | 기능 | 기능 설명 | Java 인터페이스·화면 상태 |
| --- | --- | --- | --- |
| (6) | 취소 대상 | 영화·회차·좌석을 보여주고 선택한 예매의 모든 좌석이 취소된다고 알림. | 선택한 `BookingSummary` |
| (7) | 돌아가기 버튼 | 확인 창을 닫음. | 화면 내부 |
| (8) | 예매 취소 확정 | 서버가 본인 예매인지 확인하고 취소와 좌석 해제를 함께 처리함. 완료되면 취소 기록이 포함된 목록을 갱신함. | `BookingClient.cancelBooking(sessionToken, bookingNumber)` → `listMyBookings(sessionToken)` |

**미로그인 상태**

![로그인이 필요한 예매 내역 화면의 로그인·회원가입 진입에 번호를 붙인 캡처](images/client-screens/09-history-signed-out.png)

| 표시 | 기능 | 기능 설명 | Java 인터페이스·화면 상태 |
| --- | --- | --- | --- |
| (9) | 로그인 버튼 | 로그인 화면을 열고 로그인 후 예매 내역으로 돌아올 목적지를 저장함. | 화면 전환 · 복귀 화면 `history` |
| (10) | 회원가입 링크 | 회원가입 화면을 열고 가입·로그인 후 예매 내역을 열 수 있게 함. | 화면 전환 |

**MySQL 연결**

- 목록과 상세는 서버가 세션에서 찾은 회원 번호로 `bookings.member_id`를 제한한 다음 `booking_seats`와 `screenings`·`movies`를 조회한다. 저장 당시 금액과 좌석 표시를 사용한다.
- 전체 취소를 확정하면 `bookings` 소유자와 상태를 확인하고 상태를 `CANCELLED`로 변경하면서 해당 `seat_claims`만 삭제한다. 두 변경은 함께 성공하거나 함께 취소한다. 취소 내역을 남기기 위해 `booking_seats`를 보관한다.
- 미로그인 화면은 인증 후 복귀 위치만 보관하고, 로그인 성공 이후에 본인 예매 조회를 시작한다.

### 10. 로그인

![로그인 화면의 이메일, 비밀번호, 보기, 로그인, 회원가입에 번호를 붙인 캡처](images/client-screens/10-login.png)

| 표시 | 기능 | 기능 설명 | Java 인터페이스·화면 상태 |
| --- | --- | --- | --- |
| (1) | 이메일 입력 | 이메일 형식과 빈칸을 확인함. | `LoginRequest.email` |
| (2) | 비밀번호 입력 | 비밀번호를 가려 입력받음. | `LoginRequest.password` |
| (3) | 비밀번호 보기·숨기기 | 입력값 표시 여부를 바꿈. 와이어프레임에 있는 버튼임. | 화면 내부 · `JPasswordField` 표시 설정 |
| (4) | 로그인 버튼 | 제출 중 버튼을 막고, 성공 시 회원 정보와 세션 토큰을 받음. 비밀번호 불일치·통신 실패 등을 안내함. | **구현됨** `AuthClient.login(LoginRequest)` → `LoginResult` |
| (5) | 회원가입 링크 | 회원가입으로 이동하고 예매 중이었다면 복귀 목적지를 이어감. | 화면 전환 |

현재 `ClientMain`은 로그인 성공 알림까지 연결돼 있다. 공통 창 구현에서는 로그인 결과를 받아 저장한 결제 화면이나 예매 내역으로 돌아간다. 상단 로그아웃은 회원 상태와 진행 중인 예매를 비우고 홈으로 이동한다. 서버의 `AuthService.logout(...)`는 구현돼 있고, `AuthClient`와 소켓 명령 연결은 초안이다.

**MySQL 연결**

- `AuthClient.login(...)`을 받은 서버는 이메일로 `members`를 조회하여 저장된 해시로 비밀번호를 검사한다. 성공하면 `SessionStore`에 세션을 만들고 화면에 회원 번호, 표시 이름, 세션 토큰을 돌려준다.

### 11. 회원가입

![회원가입 화면의 이름, 이메일, 비밀번호·확인, 보기, 가입과 로그인에 번호를 붙인 캡처](images/client-screens/11-sign-up.png)

| 표시 | 기능 | 기능 설명 | Java 인터페이스·화면 상태 |
| --- | --- | --- | --- |
| (1) | 표시 이름 입력 | 앞뒤 공백을 정리하고 현재 Swing 기준 1~50자를 검사함. | `SignUpRequest.displayName` |
| (2) | 이메일 입력 | 이메일 형식을 확인하고 서버의 중복 이메일 오류를 이 입력칸에서 안내함. | `SignUpRequest.email` · `EMAIL_ALREADY_EXISTS` |
| (3) | 비밀번호 입력 | 현재 Swing 서버 기준 12~128자로 확인함. | `SignUpRequest.password` |
| (4) | 비밀번호 확인 | 입력한 비밀번호와 같은지 화면에서 확인함. | 화면 내부 · 불일치 시 제출 막기 |
| (5) | 비밀번호 보기·숨기기 | 각 비밀번호 입력칸의 가림 여부를 바꿈. 시안의 두 버튼에 같은 번호를 표시함. | 화면 내부 · `JPasswordField` 표시 설정 |
| (6) | 회원가입 버튼 | 가입 후 같은 이메일·비밀번호로 로그인함. 로그인 성공 시 세션을 받아 예매 또는 내역으로 복귀함. 일반 가입이면 홈으로 이동함. | **가입·로그인 호출 구현됨** `AuthClient.signUp(SignUpRequest)` → `SignUpResult`, 이어서 `AuthClient.login(LoginRequest)` → `LoginResult`. 자동 연결은 예정 |
| (7) | 로그인 링크 | 기존 계정으로 로그인할 수 있게 로그인 화면을 엶. | 화면 전환 |

PRD 기준은 이름 1~50자, 비밀번호 12~128자다. 현재 `SignUpPanel`은 가입 성공 시 이메일을 채운 로그인 화면을 연다. 자동 로그인 연결 후 가입은 성공했으나 로그인 요청이 실패하면 가입을 다시 보내지 않고 이메일이 채워진 로그인 화면에서 로그인을 재시도한다. [회원가입·로그인 규격](auth.md)

**MySQL 연결**

- `signUp(...)`에서 이메일 중복을 검사하고 `members`에 계정을 추가한다. DB의 이메일 `UNIQUE` 제약도 중복 가입을 막는다. 저장 데이터는 회원 표시 이름, 이메일과 비밀번호 검증에 필요한 해시·솔트·반복 횟수다.
- 가입 결과는 회원 번호를 돌려준다. 이어서 `login(...)`이 `members`를 읽고 세션을 발급하면 인증 이전의 화면 흐름을 이어간다.

## MySQL 테이블 기준

패널들은 화면마다 필요한 데이터만 요청하고 서버에서 같은 테이블을 함께 사용한다. Java `movieId`는 `movies.id`, `showtimeId`는 `screenings.screening_id`, `seatId`는 `seats.seat_id`에 대응한다. 예매 소유자 칼럼의 이름은 실제 회원 SQL에 맞춰 `bookings.member_id`로 정리했다.

| 테이블 | 현재 상태 | 저장 데이터와 제약 |
| --- | --- | --- |
| `members` | SQL과 인증 연결 있음 | 이메일, 표시 이름, 비밀번호 검증값. `email` 고유 제약 |
| `movies` | 초기 SQL 작업 파일 있음. 조회 연결과 정렬 필드 추가 예정 | 제목·관람등급·장르·상영시간·이미지·상세·개봉일. 기본순은 영화 ID 오름차순. `audience_count`와 `score`는 누적관객순과 평점순에 사용 |
| `screenings` | 예정 | 영화, 상영관, 회차 시작 시각. 종료가 저장되지 않으면 시작 시각에 상영시간을 더해 반환 |
| `seats` | 예정 | 상영관과 좌석 행·열. 같은 상영관의 같은 행·열을 고유하게 식별 |
| `bookings` | 예정 | `booking_no`, `member_id`(→ `members.id`), 회차, 유형별 인원, 상태, 결제수단과 확정 당시 금액. 요청 중복 복구를 위한 고유 `request_key`는 MVP 2 |
| `booking_seats` | 예정 | 예매와 좌석의 연결, 예매 당시 행·좌석 번호. 취소 후에도 내역에 표시 |
| `seat_claims` | 예정 | 활성 점유의 회차·좌석·예매 번호. `(screening_id, seat_id)`를 기본키로 삼아 동시 중복을 막음 |

현재 스키마는 [회원 SQL](../../cinema/db/members.sql)과 로컬 작업 파일 [영화 SQL](../../cinema/db/movies.sql)에서 확인할 수 있다. 영화 SQL 링크는 작업 파일이 저장소에 반영되면 GitHub에서도 열 수 있다.

## 프론트와 백엔드가 합의할 Java 인터페이스

인증은 `cinema.client.transport.AuthClient`와 `cinema.dto.auth`의 기존 호출 형태를 사용한다. 영화 목록·상세는 `cinema.client.transport.MovieClient`와 `cinema.dto.movie`를 확장한다. 회차·좌석 조회는 `MovieClient`에, 금액·예매·취소 호출은 `cinema.client.transport.BookingClient`에 두고 예매 입력과 응답은 `cinema.dto.booking`에 두는 안이다. 화면 담당은 같은 형태의 예제 응답으로 패널을 연결하고, 서버 담당은 소켓과 MySQL 조회·저장을 연결한다.

### 조회·예매 메서드

| 인터페이스 | Java 메서드 | 화면이 받는 값 |
| --- | --- | --- |
| `AuthClient` | `SignUpResult signUp(SignUpRequest request)` | 생성된 회원 번호 또는 가입 오류. 현재 소켓에 연결됨 |
| `AuthClient` | `LoginResult login(LoginRequest request)` | 회원 정보와 세션 토큰 또는 로그인 오류. 현재 소켓에 연결됨 |
| `MovieClient` | `MovieListResult listMovies()` | 기본순으로 정렬한 `List<MovieSummary>`. `SocketMovieClient`로 소켓 조회 가능 |
| `MovieClient` | `MovieDetailResult getMovie(long movieId)` | `MovieDetail`. `SocketMovieClient`로 소켓 조회 가능 |
| `MovieClient` | `ShowtimeListResult listShowtimes(ShowtimeQuery query)` | `List<ShowtimeSummary>` |
| `MovieClient` | `SeatMapResult getSeatMap(long showtimeId)` | 로그인 없이 소켓으로 조회 가능. 성공 시 상영관의 고정 좌석 배치와 해당 회차의 점유 상태를 `List<SeatInfo>`로 반환함. 실패 시 `SeatMapErrorCode` 반환 |
| `BookingClient` | `QuoteResult getQuote(QuoteRequest request)` | `PriceQuote` |
| `BookingClient` | `SeatHoldResult holdSeats(SeatHoldRequest request)` | 확보 번호와 만료 시각. 충돌 시 좌석 ID |
| `BookingClient` | `Optional<BookingErrorCode> releaseSeatHold(ReleaseSeatHoldRequest request)` | 성공 시 빈 결과, 실패 시 오류 코드 |
| `BookingClient` | `CreateBookingResult createBooking(CreateBookingRequest request)` | 성공 시 `BookingDetail`. 좌석 충돌 시 충돌한 좌석 ID, 금액 변경 시 새 `PriceQuote` |
| `BookingClient` | `MyBookingsResult listMyBookings(String sessionToken)` | 본인 `List<BookingSummary>` |
| `BookingClient` | `BookingDetailResult getMyBooking(String sessionToken, String bookingNumber)` | 본인 `BookingDetail` |
| `BookingClient` | `CancelBookingResult cancelBooking(String sessionToken, String bookingNumber)` | 취소 반영된 `BookingDetail` |
| `AuthClient` 확장 | `LogoutResult logout(String sessionToken)` | 서버 세션 폐기 결과 |
| `BookingClient` MVP 2 | `BookingAttemptResult findBookingAttempt(String sessionToken, String requestId)` | `CONFIRMED`와 `BookingDetail`, `NOT_CONFIRMED`, 또는 조회 오류 |

### 요청과 화면 표시 자료

| 자료형 | 필드와 의미 |
| --- | --- |
| `MovieSummary` | 현재 `long movieId`, 제목·영문 제목·검색 별칭·장르·관람등급·포스터 참조값, `int runtimeMinutes`. 목록 정렬·표시를 위해 `LocalDate releaseDate`, `boolean rerelease`, `Long audienceCount`, `BigDecimal score`를 추가하는 안 |
| `MovieDetail` | `MovieSummary summary`, 줄거리, 개봉일·재개봉 여부, 공식 정보 링크, 대표 배경 참조값. 목록과 상세의 개봉 정보는 같은 영화 행에서 가져옴 |
| `MovieSort` | 화면 상태. `DEFAULT`, `RELEASE_DATE`, `AUDIENCE_COUNT`, `SCORE`. 날짜는 최신 우선, 관객 수·평점은 내림차순. 동순위는 기본순 유지, 값이 없는 작품은 뒤에 배치 |
| `ShowtimeQuery` | `Long movieId`(비어 있으면 전체), `LocalDate date`(회차 시작일), `TimeBand timeBand`(MVP 1은 `ALL`) |
| `TimeBand` | `ALL`, `MORNING`, `AFTERNOON`, `EVENING`, `LATE`. 상영 시작 시각으로 구분 |
| `ShowtimeSummary` | `long showtimeId`, `long movieId`, `String` 영화 제목·상영관 이름, `LocalDateTime` 시작·종료 일시, `int` 전체·잔여 좌석 수, 상태(`AVAILABLE`·`CLOSED`·`SOLD_OUT`) |
| `SeatInfo` | `long seatId`, `String row`, `int number`, `SeatStatus status`. `seatName()`으로 좌석명(`A1` 등), `available()`로 선택 가능 여부를 얻음 |
| `SeatStatus` | `AVAILABLE`은 선택 가능, `HELD`는 만료 전 임시 확보, `CONFIRMED`는 예매 확정. 임시 확보가 만료된 자리는 다시 선택 가능 |
| `AudienceCounts` | `int general`, `youth`, `senior`, `preferential`. 합계는 네 값을 더해 구함 |
| `QuoteRequest` | `long showtimeId`, `AudienceCounts audience` |
| `PriceQuote` | `int` 인당 기본요금·기본 합계·할인액·최종 금액(원), `int` 할인율(%) |
| `PaymentMethod` | MVP 1의 `CARD`. MVP 2의 `BANK_TRANSFER`, `SAMSUNG_PAY`, `KAKAO_PAY` |
| `CreateBookingRequest` | `String sessionToken`, `long showtimeId`, `AudienceCounts audience`, `List<Long> seatIds`, `PaymentMethod paymentMethod`, `int expectedTotalAmount`(마지막으로 확인한 원 단위 금액). MVP 2에서 `String requestId` 추가 |
| `BookingSummary` | `String bookingNumber`, 영화 제목, 회차 일시·상영관, 인원 구분, 좌석명 목록, 예매 시각, 상태(`ACTIVE`·`CANCELLED`) |
| `BookingDetail` | `BookingSummary`, 관람등급·상영시간, 결제수단, 예매 당시 `PriceQuote` |

회차가 같은 시각에 여러 상영관에 있어도 `showtimeId`로 구분한다. `getQuote(...)`는 로그인 전에도 사용할 수 있다. `expectedTotalAmount`는 사용자가 마지막으로 확인한 금액이며 서버가 회차와 인원으로 계산한 값과 비교한다. 좌석명은 화면에 보여주고, 저장 요청에는 좌석 ID를 보낸다. 보호가 필요한 예매 요청에는 세션 토큰을 전달하고 서버가 토큰에 연결된 회원으로 소유자를 확인한다.

기본 응답은 기존 인증 코드처럼 성공 여부와 결과 또는 오류 코드를 담는 방식으로 맞춘다. 조회가 성공했지만 결과가 없으면 빈 목록을 반환한다. 예매 완료와 본인 내역에는 서버에서 확정 당시 저장한 금액과 결제수단을 같은 값으로 보여준다.

예를 들어 일반 1명과 청소년 1명이 `showtimeId=42`의 B4·B5를 고르면, 결제 화면은 두 좌석의 ID와 `CARD`를 서버에 보낸다. 서버가 예매를 확정하면 받은 예매번호와 최종 금액으로 완료 화면을 열고, B5를 다른 사람이 먼저 예매했다면 `SEAT_CONFLICT` 응답에 포함된 B5의 ID를 이용해 그 좌석만 선택에서 해제한다.

### 오류 응답과 화면 동작

| 오류 코드 초안 | 화면에서 할 일 |
| --- | --- |
| `INVALID_INPUT` | 인원 합계나 좌석 수 등을 확인하게 하고 다음 단계로 진행을 막음 |
| `SESSION_EXPIRED` | 로그인 화면으로 보내고, 예매 중이면 진행 중인 선택과 복귀 목적지를 보관함 |
| `SHOWTIME_NOT_FOUND` | 조회한 회차가 없다고 안내하고 다른 회차를 고르게 함 |
| `SHOWTIME_CLOSED` | 회차 목록을 새로 읽고 다른 회차를 고르게 함 |
| `SEAT_CONFLICT` | 최신 좌석을 조회하고 충돌한 좌석을 선택에서 해제함 |
| `PAYMENT_DECLINED` | 모의 승인이 거절됐음을 안내하고 다시 시도할 수 있게 함 |
| `BOOKING_NOT_FOUND` | 없거나 본인이 열 수 없는 예매의 상세·취소를 막고 목록으로 복귀함 |
| `MOVIE_NOT_FOUND` | 상세 창에 영화를 찾을 수 없다고 안내하고 기존 검색·필터를 유지함 |
| `PRICE_CHANGED` | 서버가 보낸 새 견적을 표시하고 사용자가 다시 확인하면 확정 요청을 보냄 |
| `ALREADY_CANCELLED` | 내역을 갱신해 취소 완료를 표시하고 취소 버튼을 숨김 |
| `NETWORK_ERROR`, `REQUEST_TIMEOUT` | 조회는 다시 시도할 수 있게 하고, 예매 확정 요청은 내역이나 요청 번호로 결과를 먼저 확인하게 함 |
| `SERVER_ERROR` | 처리 오류를 안내하고 현재 화면과 입력을 유지함 |

## 구현 순서와 확인 기준

1. **MVP 1**은 공통 메뉴·인증 → 영화 검색·정렬과 회차 조회 → 인원·좌석 → 내용 확인·카드 모의 결제 → 완료·본인 내역·전체 취소 순서로 연결한다. 모든 관람 유형의 기본요금은 1인 **12,000원**으로 한다.
2. **MVP 2**는 시간대 필터와 익일 표기, 심야 할인과 모의 수단 선택, 응답이 끊긴 예매의 결과 확인을 붙인다. 시작 시각 기준으로 오전 **06:00~11:59**, 오후 **12:00~17:59**, 저녁 **18:00~21:59**, 심야 **22:00~다음 날 05:59**를 적용한다. 심야 시작 회차의 **10% 할인**은 임시 기준이며, 22:00은 포함하고 06:00은 제외한다.
3. **팀에서 확정할 값**은 관람 유형별 실제 요금·자격, 취소 가능 기한, 상영 데이터 제공 방식이다. 달력의 관람일은 우선 회차의 실제 시작일로 조회한다.

| 함께 확인할 시나리오 | 완료 기준 |
| --- | --- |
| 영화 검색·정렬 | 검색어·장르·등급을 적용한 채 네 정렬을 바꿔도 조건을 유지함. 같은 값은 기본순을 유지하고 새 조회 요청 없이 결과를 갱신함 |
| 영화 경로와 빠른예매 경로 | 같은 회차를 고르면 동일한 `showtimeId`로 같은 좌석 화면에 도착함 |
| 입력·선택 제한 | 잘못된 가입 입력, 시작한·매진 회차, 0명, 인원과 좌석 수 불일치가 각각 해당 화면에서 안내됨 |
| 로그인 복귀 | 예매 도중 가입·로그인을 마쳐도 기존 회차·인원·좌석으로 모의 결제를 이어감 |
| 동시 예매와 전체 취소 | 같은 회차의 같은 좌석은 한 건만 확정되고, 본인이 취소하면 좌석은 다시 선택 가능하며 취소 기록은 남음 |
| 복수 계정과 가격 | 다른 회원의 예매는 볼 수 없고, 확인·결제와 확정 금액이 일치하며 완료·상세의 저장 금액도 같음 |
| MVP 2 시간대와 재요청 | 21:59·22:00·05:59·06:00 경계를 구분하고, 같은 요청 번호의 재전송으로 예매가 두 건 생기지 않음 |
