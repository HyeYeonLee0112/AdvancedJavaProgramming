# 영화 예매 데이터베이스 설계서

| 문서 정보 | 내용 |
| --- | --- |
| 버전 | v1.3 |
| 변경 일자 | 2026-12-13 |
| 변경 내용 | 관리자 권한·종영일·편성 이력 필드와 적용 순서, 종료 회차 집계 및 시연 데이터 재실행 기준 반영 |
| 작성자 | Codex |
| 작성 시간 | 2026-12-13 19:06 KST |
| 기준 문서 | [이전 버전 v1.2](design-v1.2.md) · [PRD v1.5](../prd/PRD-v1.5.md) |

같은 영화가 1관과 2관에서 동시에 시작해도 예매할 때는 어느 상영관의 어느 회차인지 구분해야 합니다. 영화 정보는 `movies`에 한 번 저장하고, 상영관과 시작 시각은 회차마다 `screenings`에 저장합니다. A1 같은 좌석의 위치는 상영관마다 한 번 정하고, 그 좌석이 특정 회차에서 찼는지는 `seat_claims`로 확인합니다.

| 기준 | 내용 |
| --- | --- |
| 대상 | 회원·영화·상영관·좌석·회차·좌석 점유·임시 확보·예매·예매 좌석 9개 테이블과 관리자 기능의 저장·조회 규칙 |
| 신규 DB 적용 순서 | [members.sql](../../cinema/db/members.sql) → [member_roles.sql](../../cinema/db/member_roles.sql) → [movies.sql](../../cinema/db/movies.sql) → [movie_end_date.sql](../../cinema/db/movie_end_date.sql) → [showtimes.sql](../../cinema/db/showtimes.sql) → [seat_holds.sql](../../cinema/db/seat_holds.sql) → [bookings.sql](../../cinema/db/bookings.sql) → [screening_schedule.sql](../../cinema/db/screening_schedule.sql) |
| 기존 고객 예매 DB | 기본 5개 스크립트가 적용된 경우 `member_roles.sql`, `movie_end_date.sql`, `screening_schedule.sql`의 적용 여부를 확인하고 누락된 변경만 적용합니다. |

## ERD · 테이블 관계

ERD는 테이블 사이에 **한 행이 상대 테이블의 몇 행과 연결되는지** 보여 주는 그림입니다. 아래 그림의 `||`는 정확히 한 건, `o|`는 0건 또는 1건, `o{`는 0건 이상을 뜻합니다. 그림에는 관계를 읽는 데 필요한 주요 필드와 대표 필드를 표시했습니다.

```mermaid
erDiagram
    direction LR
    movies ||..o{ screenings : "상영 회차"
    auditoriums ||..o{ screenings : "상영 일정"
    auditoriums ||..o{ seats : "좌석 배치"
    screenings ||--o{ seat_claims : "회차별 점유"
    seats ||--o{ seat_claims : "좌석별 점유"
    members ||..o{ seat_holds : "회원의 확보"
    screenings ||..o{ seat_holds : "회차별 확보"
    seat_holds o|..o{ seat_claims : "확보 묶음"
    members ||..o{ bookings : "회원의 예매"
    seat_holds ||..o| bookings : "확보 한 건의 확정"
    bookings ||--o{ booking_seats : "예매 좌석"
    seats ||--o{ booking_seats : "좌석별 예매 이력"

    members {
        BIGINT id PK
        VARCHAR email UK
        VARCHAR display_name
        ENUM member_role
    }
    movies {
        BIGINT id PK
        VARCHAR title
        SMALLINT runtime_minutes
        DATE release_date
        DATE end_date
        BOOLEAN is_showing
    }
    auditoriums {
        BIGINT auditorium_id PK
        VARCHAR name UK
    }
    screenings {
        BIGINT screening_id PK
        BIGINT movie_id FK
        BIGINT auditorium_id FK
        DATETIME starts_at
        DATETIME removed_at
        TINYINT active_slot
    }
    seats {
        BIGINT seat_id PK
        BIGINT auditorium_id FK
        VARCHAR seat_row
        SMALLINT seat_number
    }
    seat_claims {
        BIGINT screening_id PK, FK
        BIGINT seat_id PK, FK
        BIGINT auditorium_id FK
        ENUM claim_state
        DATETIME expires_at
        BIGINT hold_id FK
    }
    seat_holds {
        BIGINT hold_id PK
        BIGINT member_id FK
        BIGINT screening_id FK
        CHAR attempt_id
        DATETIME expires_at
        DATETIME released_at
    }
    bookings {
        BIGINT booking_id PK
        VARCHAR booking_no UK
        BIGINT member_id FK
        BIGINT screening_id FK
        BIGINT hold_id FK, UK
        CHAR request_key
        ENUM status
    }
    booking_seats {
        BIGINT booking_id PK, FK
        BIGINT seat_id PK, FK
        VARCHAR seat_name
    }
```

### 일대일·일대다·다대다 읽기

| 관계 | 뜻 | 현재 설계에서 읽는 법 |
| --- | --- | --- |
| **일대일 (1:1)** | 서로 연결되는 행이 양쪽 모두 최대 한 건입니다. | 확보 한 건은 확정 예매 최대 한 건으로 이어집니다. |
| **일대다 (1:N)** | 한쪽 행 하나에 반대쪽 행 여러 개가 연결될 수 있습니다. 반대쪽 행 하나는 한쪽의 행 하나에 속합니다. | 영화 한 편에 여러 회차가 생길 수 있고, 회차 한 건은 영화 한 편을 가리킵니다. |
| **다대다 (N:M)** | 양쪽 모두 상대 테이블의 여러 행과 연결될 수 있습니다. | 한 회차에서 여러 좌석이 점유될 수 있고, 한 좌석은 여러 회차에서 각각 점유될 수 있습니다. 각 조합을 `seat_claims`에 저장합니다. |

| 연결 | 관계 | 각 방향으로 읽기 |
| --- | --- | --- |
| `movies` → `screenings` | 일대다 (1:N) | 영화 한 편에 회차가 0개 이상, 회차 한 건에 영화가 정확히 한 편입니다. |
| `auditoriums` → `screenings` | 일대다 (1:N) | 상영관 한 곳에 회차가 0개 이상, 회차 한 건에 상영관이 정확히 한 곳입니다. |
| `auditoriums` → `seats` | 일대다 (1:N) | 상영관 한 곳에 좌석이 0개 이상, 좌석 한 자리는 정확히 한 관에 속합니다. |
| `screenings` → `seat_claims` | 일대다 (1:N) | 회차 한 건에 점유 기록이 0건 이상, 점유 기록 한 건에 회차가 정확히 한 건입니다. |
| `seats` → `seat_claims` | 일대다 (1:N) | 좌석 한 자리에 회차별 점유 기록이 0건 이상, 점유 기록 한 건에 좌석이 정확히 한 자리입니다. |
| `members`, `screenings` → `seat_holds` | 일대다 (1:N) | 확보 한 건은 회원 한 명과 회차 한 건에 연결됩니다. |
| `seat_holds` → `seat_claims` | 일대다 (1:N) | 확보 한 건이 고른 좌석 여러 자리를 묶습니다. 이전 점유 행은 확보 ID가 없을 수 있습니다. |
| `members` → `bookings` | 일대다 (1:N) | 회원 한 명은 여러 건을 예매할 수 있고, 서버는 이 회원 번호로 내역을 제한합니다. |
| `seat_holds` → `bookings` | 일대일 (1:0..1) | 확보는 예매가 되기 전에도 존재하며, 확정된 예매는 정확히 한 회차의 확보를 가리킵니다. |
| `bookings`, `seats` → `booking_seats` | 일대다 (1:N) | 예매와 좌석 사이에서 예매 당시 좌석명을 함께 보존합니다. |

`screenings`와 `seats` 사이의 **다대다 관계**는 그림에서 `seat_claims`를 향하는 두 개의 일대다 관계로 표현됩니다. 예를 들어 1관 A1은 듄 19시 회차와 최종면접 15시 회차에서 각각 확정될 수 있습니다. 같은 회차에서 A1을 두 번 점유하지 못하게 `(screening_id, seat_id)`를 기본키로 사용합니다.

`seat_claims.auditorium_id`는 회차와 좌석을 연결하는 두 외래키에 공통으로 들어갑니다. 1관 회차에 2관 좌석을 붙이면 DB가 저장을 거절합니다. ERD의 실선은 참조하는 값이 자식 테이블의 기본키에 포함될 때, 점선은 외래키가 자식 테이블의 기본키에 포함되지 않을 때 사용합니다. 관계의 건수는 선 끝의 기호로 읽습니다. `bookings`의 `(screening_id, hold_id)` 복합 외래키는 저장한 회차와 확보 당시 회차가 같은지 확인합니다.

## SQL 설정 읽는 법

| 설정 | 뜻과 쓰는 이유 |
| --- | --- |
| `PRIMARY KEY` · PK | 행 하나를 찾는 고유 번호 또는 번호 조합입니다. 같은 값과 `NULL`을 허용하지 않습니다. |
| `FOREIGN KEY` · FK | 다른 테이블의 번호를 참조합니다. 존재하지 않는 영화 번호로 회차를 등록하는 일을 막습니다. |
| `UNIQUE` · UK | 같은 값의 중복을 막습니다. 여러 필드를 괄호에 넣으면 그 **값의 조합**이 같을 때 중복으로 봅니다. |
| `NOT NULL` / `NULL` | 값이 꼭 필요하면 `NOT NULL`, 미집계처럼 값이 없을 수 있으면 `NULL`을 허용합니다. `NULL`과 숫자 `0`, 빈 문자열 `''`은 서로 다른 값입니다. |
| `DEFAULT` / `AUTO_INCREMENT` | 필드를 생략했을 때 기본값을 쓰거나, 새 행의 번호를 MySQL이 발급하게 합니다. 자동 번호는 고유 번호를 만들기 위한 것으로 중간 번호가 비어도 정상입니다. |
| `CHECK` | 필드 값이나 조합이 정해진 조건을 만족하는지 저장 전에 확인합니다. 예를 들어 임시 확보에는 만료 시각이 필수입니다. |
| `INDEX` | 날짜 범위 같은 조건으로 행을 빠르게 찾도록 돕습니다. 일반 인덱스에 같은 값이 여러 번 있어도 됩니다. |
| `VARCHAR(N)` / `VARBINARY(N)` | 앞은 최대 N글자의 텍스트, 뒤는 최대 N바이트의 데이터를 저장합니다. 비밀번호 계산 결과는 바이트 배열로 저장합니다. |
| `UNSIGNED` | 0 이상인 정수만 담을 수 있게 합니다. 상영시간과 좌석 번호에 음수가 들어가지 않게 하지만, 0을 막으려면 별도 검증이 필요합니다. |
| `InnoDB` / `utf8mb4` | 모든 테이블은 외래키와 트랜잭션을 지원하는 InnoDB를 사용합니다. 기본 문자셋은 한글 등을 저장할 수 있는 `utf8mb4`입니다. 회원 이메일만 필드에서 `ascii`로 지정합니다. |

## 테이블 명세

### members · 회원과 로그인 확인 정보

회원 한 명이 한 행입니다. 로그인할 때 이메일로 회원을 찾고, 저장된 솔트와 반복 횟수로 입력 비밀번호를 다시 계산해 저장된 해시와 확인합니다. [members.sql](../../cinema/db/members.sql) · [로그인 처리](../../cinema/src/main/java/cinema/server/auth/AuthService.java)

| 필드 | MySQL 자료형 | 비워둘 수 있나 · 기본값 | 저장하는 값과 설정 이유 |
| --- | --- | --- | --- |
| `id` | `BIGINT` | 필수 · 자동 번호 | 회원 고유 번호(PK). 같은 표시 이름을 쓰는 두 회원도 번호로 구분합니다. |
| `email` | `VARCHAR(254)` | 필수 · 없음 | 로그인에 쓰는 주소(UK). `ascii`는 영문 이메일에 맞춘 문자셋이고, `ascii_bin`은 대소문자를 구분해 비교합니다. Java에서는 저장과 조회 전에 앞뒤 공백을 제거하고 소문자로 통일합니다. |
| `display_name` | `VARCHAR(50)` | 필수 · 없음 | 화면에 보여 줄 이름입니다. 한글을 담을 수 있고 여러 회원이 같은 이름을 쓸 수 있습니다. |
| `member_role` | `ENUM('CUSTOMER', 'ADMIN')` | 필수 · `CUSTOMER` | 회원의 현재 권한입니다. 관리자는 `ADMIN`으로 지정합니다. |
| `password_salt` | `VARBINARY(16)` | 필수 · 없음 | 가입할 때 만든 무작위 16바이트입니다. 같은 비밀번호를 고른 회원도 다른 해시가 나오도록 계산에 함께 넣습니다. |
| `password_hash` | `VARBINARY(32)` | 필수 · 없음 | PBKDF2로 계산한 32바이트 결과입니다. 로그인할 때 다시 계산한 결과와 비교합니다. |
| `password_iterations` | `INT UNSIGNED` | 필수 · 없음 | 가입 당시 PBKDF2 계산 반복 횟수입니다. 새 회원의 설정이 바뀌어도 기존 회원의 값을 같은 방법으로 확인할 수 있습니다. |

`uq_members_email`은 동일한 이메일을 중복 저장하지 못하게 합니다. 앱에서 가입 요청이 동시에 들어와도 DB가 중복 행을 막습니다.

### movies · 영화 목록과 상세 정보

영화 한 편이 한 행입니다. 제목·등급·포스터 같은 목록 정보와 줄거리·공식 링크 같은 상세 정보를 함께 저장합니다. [movies.sql](../../cinema/db/movies.sql)

| 필드 | MySQL 자료형 | 비워둘 수 있나 · 기본값 | 저장하는 값과 설정 이유 |
| --- | --- | --- | --- |
| `id` | `BIGINT` | 필수 · 자동 번호 | 영화 고유 번호(PK). Java의 `movieId`와 회차의 `movie_id`가 가리키는 값입니다. |
| `title` | `VARCHAR(160)` | 필수 · 없음 | 목록·상세·회차 화면에 공통으로 보여 줄 영화 제목입니다. |
| `english_title` | `VARCHAR(160)` | 필수 · `''` | 영문 제목을 검색 등에 활용합니다. 미등록 시 빈 문자열로 표현합니다. |
| `search_alias` | `VARCHAR(160)` | 필수 · `''` | 정식 제목 외에 검색에 쓰는 별칭입니다. 예를 들어 `CHIIKAWA`를 저장합니다. |
| `genre` | `VARCHAR(40)` | 필수 · 없음 | SF, 애니메이션 같은 장르를 표시하고 분류할 때 씁니다. |
| `rating` | `VARCHAR(30)` | 필수 · 없음 | ‘12세 이상’처럼 관람 등급을 설명하는 문구입니다. |
| `runtime_minutes` | `SMALLINT UNSIGNED` | 필수 · 없음 | 분 단위 상영시간입니다. 상세에 표시하고 회차 시작에 더해 예상 종료 시각을 계산할 수 있습니다. |
| `poster_ref` | `VARCHAR(255)` | 필수 · `''` | 카드에 쓸 포스터의 경로입니다. 예를 들어 `/movies/dune.jpg`를 저장합니다. |
| `synopsis` | `VARCHAR(1500)` | 필수 · 없음 | 상세 창과 대표 영화 소개에 쓸 줄거리입니다. 제목보다 긴 텍스트를 담습니다. |
| `release_date` | `DATE` | 필수 · 없음 | 개봉일이나 시안이 사용하는 재개봉 날짜입니다. 날짜만 저장하며 개봉일순 정렬에도 쓸 수 있습니다. |
| `end_date` | `DATE` | 가능 · `NULL` | 마지막 상영일입니다. 미정이면 비워 두며 `chk_movie_dates`는 개봉일과 같거나 이후인 날짜만 허용합니다. |
| `is_rerelease` | `BOOLEAN` | 필수 · `FALSE` | 재개봉 표기를 붙일지 결정합니다. 등록 시 생략하면 일반 개봉으로 취급합니다. |
| `official_url` | `VARCHAR(512)` | 필수 · `''` | 공식 영화 정보 페이지를 열 때 쓰는 주소입니다. |
| `backdrop_ref` | `VARCHAR(255)` | 필수 · `''` | 홈 대표 영화에 쓸 가로 배경 이미지의 경로입니다. |
| `is_showing` | `BOOLEAN` | 필수 · `TRUE` | 신규 판매 허용 여부입니다. 고객 목록에서는 개봉일·종영일도 확인합니다. |
| `audience_count` | `BIGINT` | 가능 · `NULL` | 누적 관객 수입니다. 큰 정수를 담을 수 있고, 미집계와 실제 0명을 구분합니다. |
| `score` | `DECIMAL(4,2)` | 가능 · `NULL` | 평점입니다. `8.50` 같은 값을 소수 둘째 자리까지 저장하며, 미집계와 0.00을 구분합니다. |

`BOOLEAN`은 MySQL에서 `TINYINT(1)`로 표시될 수 있습니다. 현재 SQL은 영화 목록을 가져올 때 상영 중인 영화만 선택할 수 있도록 상태 값을 두고, 관객 수와 평점의 허용 범위는 별도의 `CHECK`로 지정하지 않았습니다.

### auditoriums · 상영관

상영관 한 곳이 한 행입니다. 좌석 배치와 상영 회차가 모두 이 번호를 사용합니다. [showtimes.sql](../../cinema/db/showtimes.sql)

| 필드 | MySQL 자료형 | 비워둘 수 있나 · 기본값 | 저장하는 값과 설정 이유 |
| --- | --- | --- | --- |
| `auditorium_id` | `BIGINT` | 필수 · 자동 번호 | 상영관 고유 번호(PK). 좌석과 회차에서 상영관을 안정적으로 참조할 수 있습니다. |
| `name` | `VARCHAR(40)` | 필수 · 없음 | 화면에 표시할 관 이름(UK)입니다. 같은 이름의 상영관이 두 번 생기는 것을 막고, 시연 SQL도 이름으로 관 번호를 찾습니다. |

### seats · 상영관의 실제 좌석 배치

상영관에 설치된 좌석 한 자리가 한 행입니다. Swing과 같은 A~F행, 1~8열로 모든 관에 48석을 준비합니다. 같은 A1도 1관과 2관에서는 서로 다른 좌석입니다. [showtimes.sql](../../cinema/db/showtimes.sql)

| 필드 | MySQL 자료형 | 비워둘 수 있나 · 기본값 | 저장하는 값과 설정 이유 |
| --- | --- | --- | --- |
| `seat_id` | `BIGINT` | 필수 · 자동 번호 | 좌석 고유 번호(PK). Java에서 좌석을 선택하거나 점유에 연결할 때 사용합니다. |
| `auditorium_id` | `BIGINT` | 필수 · 없음 | 좌석이 설치된 관 번호입니다(FK → `auditoriums.auditorium_id`). 관별로 좌석 배치를 불러올 수 있습니다. |
| `seat_row` | `VARCHAR(4)` | 필수 · 없음 | A나 AA처럼 좌석의 행을 표시하는 문자입니다. |
| `seat_number` | `SMALLINT UNSIGNED` | 필수 · 없음 | 해당 행의 좌석 번호입니다. A행 3번은 화면에서 A3으로 만들 수 있고 번호순으로 정렬할 수 있습니다. |

- `UNIQUE (auditorium_id, seat_row, seat_number)`는 같은 관의 A1이 중복 등록되지 않게 합니다.
- `UNIQUE (auditorium_id, seat_id)`는 점유 테이블이 관 번호와 좌석 번호를 한 쌍으로 참조할 수 있도록 합니다.

### screenings · 상영 시간표

영화 한 편을 특정 상영관에서 특정 시각에 틀기로 한 일정 하나가 한 행입니다. 영화 번호가 같아도 회차 번호는 각각 따로 발급됩니다. [showtimes.sql](../../cinema/db/showtimes.sql)

| 필드 | MySQL 자료형 | 비워둘 수 있나 · 기본값 | 저장하는 값과 설정 이유 |
| --- | --- | --- | --- |
| `screening_id` | `BIGINT` | 필수 · 자동 번호 | 회차 고유 번호(PK). 화면이 좌석 조회에 넘기는 `showtimeId`에 대응합니다. |
| `movie_id` | `BIGINT` | 필수 · 없음 | 이 회차에서 트는 영화의 번호입니다(FK → `movies.id`). 제목이나 상영시간은 이 번호로 영화 테이블에서 읽습니다. |
| `auditorium_id` | `BIGINT` | 필수 · 없음 | 상영할 관의 번호입니다(FK → `auditoriums.auditorium_id`). 회차의 관 이름과 좌석 배치를 찾는 기준입니다. |
| `starts_at` | `DATETIME` | 필수 · 없음 | 상영 시작 날짜와 시각입니다. 극장 현지 시각으로 쓰며 `DATETIME` 값 자체에는 시간대가 들어 있지 않습니다. |
| `removed_at` | `DATETIME` | 가능 · `NULL` | 편성에서 제외한 시각입니다. 현재 편성은 `NULL`입니다. |
| `active_slot` | `TINYINT` | 자동 계산 · 저장 | 현재 편성이면 1, 제외한 회차이면 `NULL`입니다. |

- [screening_schedule.sql](../../cinema/db/screening_schedule.sql)은 기존 관·시작 시각의 고유 조건을 `UNIQUE (auditorium_id, starts_at, active_slot)`으로 교체합니다. 같은 관과 시작 시각에는 현재 회차 하나만 허용하며 제외한 회차는 여러 건 보존할 수 있습니다. 시작 시각이 다른 두 회차의 상영 중첩 여부는 이 제약만으로 판단할 수 없습니다.
- `UNIQUE (auditorium_id, screening_id)`는 점유 테이블이 상영관 번호와 회차 번호를 함께 참조하게 합니다.
- `INDEX (starts_at, screening_id)`는 특정 날짜의 시작 시각 범위를 찾고, 시작 시각이 같을 때 회차 번호순으로 읽는 데 쓰는 인덱스입니다.
- 종료 일시는 `starts_at + runtime_minutes`로 계산합니다. 예를 들어 23:00에 시작한 128분 영화는 다음 날 01:08에 끝납니다.

### seat_claims · 회차별 좌석 점유

어느 회차에서 어느 좌석을 임시 확보했거나 확정했는지 한 행으로 표현합니다. S03에서 잔여석을 읽는 데 필요한 테이블입니다. [showtimes.sql](../../cinema/db/showtimes.sql)

| 필드 | MySQL 자료형 | 비워둘 수 있나 · 기본값 | 저장하는 값과 설정 이유 |
| --- | --- | --- | --- |
| `screening_id` | `BIGINT` | 필수 · 없음 | 점유가 적용되는 회차 번호입니다. 같은 좌석도 회차마다 별도로 계산합니다. 복합 PK와 회차 FK에 참여합니다. |
| `seat_id` | `BIGINT` | 필수 · 없음 | 점유된 실제 좌석의 번호입니다. 복합 PK와 좌석 FK에 참여합니다. |
| `auditorium_id` | `BIGINT` | 필수 · 없음 | 회차와 실제 좌석이 같은 관에 속하는지 두 외래키로 검증할 때 쓰는 공통 관 번호입니다. |
| `claim_state` | `ENUM('HELD', 'CONFIRMED')` | 필수 · 없음 | `HELD`는 결제 과정의 임시 확보, `CONFIRMED`는 확정된 점유입니다. 잔여석에서 제외하는 조건이 상태마다 달라집니다. |
| `expires_at` | `DATETIME` | 가능 · `NULL` | 임시 확보가 끝나는 시각입니다. 확정된 점유는 임시 확보 만료 시각을 사용하지 않아 `NULL`을 저장합니다. |
| `hold_id` | `BIGINT` | 가능 · `NULL` | 어느 확보 묶음에서 생긴 점유인지 기록합니다. `seat_holds.sql`에서 추가하며 기존 행이 이 열을 비워 둘 수 있습니다. |

| 제약 | 보장하는 규칙 |
| --- | --- |
| `PRIMARY KEY (screening_id, seat_id)` | 같은 회차의 같은 자리에 점유 행을 한 건만 만들 수 있습니다. 다른 회차에서는 같은 자리를 다시 사용할 수 있습니다. |
| `FOREIGN KEY (auditorium_id, screening_id)` | 관 번호와 회차 번호의 조합이 `screenings`에 실제로 있어야 합니다. |
| `FOREIGN KEY (auditorium_id, seat_id)` | 같은 관 번호와 좌석 번호의 조합이 `seats`에도 있어야 합니다. 위 외래키와 함께 1관 시간표에 2관 좌석을 잘못 붙이는 입력을 막습니다. |
| `FOREIGN KEY (screening_id, hold_id)` | 확보 ID가 있으면 같은 회차에 속하는 `seat_holds` 행만 참조합니다. |
| `CHECK` | `HELD`는 만료 시각이 있어야 하고, `CONFIRMED`는 만료 시각이 `NULL`이어야 합니다. |

조회 시각이 만료 시각과 같거나 늦으면 잔여석 계산에서 점유로 세지 않습니다. 서버는 해당 좌석을 다시 확보할 때 만료된 점유 행만 정리합니다. [PRD v1.5](../prd/PRD-v1.5.md)

### seat_holds · 결제 진입 시 임시 확보

같은 회차의 선택 좌석을 한 묶음으로 확보합니다. 성공하면 서버가 `hold_id`와 최초 만료 시각을 반환합니다. [seat_holds.sql](../../cinema/db/seat_holds.sql)

| 필드 | MySQL 자료형 | 비워둘 수 있나 · 기본값 | 저장하는 값과 설정 이유 |
| --- | --- | --- | --- |
| `hold_id` | `BIGINT` | 필수 · 자동 번호 | 확보 고유 번호(PK). 좌석 상태 변경과 예매 확정에서 사용합니다. |
| `member_id` | `BIGINT` | 필수 · 없음 | 확보 소유 회원(FK → `members.id`). |
| `attempt_id` | `CHAR(36)` | 필수 · 없음 | 화면이 생성한 결제 진입 시도의 UUID. 같은 회원의 같은 시도는 기존 확보 결과를 재사용합니다. |
| `screening_id` | `BIGINT` | 필수 · 없음 | 확보한 회차(FK → `screenings.screening_id`). |
| `seat_key` | `VARCHAR(119)` | 필수 · 없음 | 선택 좌석 ID를 정렬해 만든 문자열. 확보 이후 입력이 같은 묶음인지 비교합니다. |
| `general_count`, `youth_count`, `senior_count`, `preferential_count` | 각각 `TINYINT UNSIGNED` | 필수 · 없음 | 확보 당시의 일반·청소년·경로·우대 인원입니다. |
| `expires_at` | `DATETIME` | 필수 · 없음 | 최초 만료 시각입니다. 기본 300초이며 회차 시작이 더 빠르면 그 시각을 사용합니다. |
| `released_at` | `DATETIME` | 가능 · `NULL` | 사용자가 직접 해제한 시각입니다. `bookings.sql`이 이 열을 추가합니다. |

`UNIQUE (member_id, attempt_id)`는 중복 진입으로 확보 시간을 다시 늘리거나 좌석을 추가로 잡는 일을 막는 기준입니다. `UNIQUE (screening_id, hold_id)`는 회차와 확보가 같은 조합을 참조하게 합니다.

### bookings · 확정된 예매와 취소 상태

예매 한 건당 한 행입니다. 예매가 취소되면 상태를 바꾸고, 좌석명과 확정 당시 인원·수단·금액은 내역에 남깁니다. [bookings.sql](../../cinema/db/bookings.sql)

| 필드 | MySQL 자료형 | 비워둘 수 있나 · 기본값 | 저장하는 값과 설정 이유 |
| --- | --- | --- | --- |
| `booking_id` | `BIGINT` | 필수 · 자동 번호 | DB 내부 예매 고유 번호(PK). |
| `booking_no` | `VARCHAR(40)` | 필수 · 없음 | 고객에게 표시할 고유 예매번호(UK). |
| `member_id` | `BIGINT` | 필수 · 없음 | 예매 소유 회원(FK → `members.id`). 목록·상세·취소의 소유자 조건입니다. |
| `screening_id`, `hold_id` | 각각 `BIGINT` | 필수 · 없음 | `seat_holds(screening_id, hold_id)`의 조합을 참조합니다. `hold_id`는 고유해 같은 확보를 두 번 확정할 수 없습니다. |
| `general_count`, `youth_count`, `senior_count`, `preferential_count` | 각각 `TINYINT UNSIGNED` | 필수 · 없음 | 확정 당시 유형별 인원입니다. 합계는 1~6명입니다. |
| `payment_method` | `ENUM('CARD', 'BANK_TRANSFER', 'SAMSUNG_PAY', 'KAKAO_PAY')` | 필수 · 없음 | 모의 결제에서 고른 수단입니다. |
| `unit_price`, `base_amount`, `discount_amount`, `total_amount` | 각각 `INT UNSIGNED` | 필수 · 없음 | 확정 당시 인당 요금, 기본 합계, 할인액, 최종 금액을 원 단위로 저장합니다. |
| `discount_rate` | `TINYINT UNSIGNED` | 필수 · 없음 | 확정 할인율입니다. DB가 100 이하와 금액 일치(`base_amount = total_amount + discount_amount`)를 확인합니다. |
| `status` | `ENUM('ACTIVE', 'CANCELLED')` | 필수 · `ACTIVE` | 현재 예매 상태입니다. |
| `booked_at` | `DATETIME` | 필수 · `CURRENT_TIMESTAMP` | 예매 저장 시각입니다. 본인 목록은 최신순으로 표시합니다. |
| `request_key` | `CHAR(36)` | 가능 · `NULL` | 응답 유실 뒤 예매를 찾을 UUID입니다. 이전 예매 행은 `NULL`을 허용하며, 현재 확정 요청은 서버에서 UUID를 확인합니다. |

`UNIQUE (member_id, request_key)`는 같은 회원과 요청 번호의 예매가 중복 저장되는 일을 막습니다. `attempt_id`는 확보 시도, `hold_id`는 실제 확보, `request_key`는 예매 확정 요청을 각각 가리킵니다.

### booking_seats · 예매 당시의 좌석명

확정한 예매의 각 좌석을 한 행씩 보관합니다. 현재 판매 가능 여부는 `seat_claims`로 판단하며 예매 내역은 이 테이블에서 읽습니다. [bookings.sql](../../cinema/db/bookings.sql)

| 필드 | MySQL 자료형 | 비워둘 수 있나 · 기본값 | 저장하는 값과 설정 이유 |
| --- | --- | --- | --- |
| `booking_id` | `BIGINT` | 필수 · 없음 | 예매 ID(FK → `bookings.booking_id`). |
| `seat_id` | `BIGINT` | 필수 · 없음 | 좌석 ID(FK → `seats.seat_id`). |
| `seat_name` | `VARCHAR(12)` | 필수 · 없음 | 예매 당시 표시한 좌석명입니다. |

`PRIMARY KEY (booking_id, seat_id)`로 한 예매에 같은 좌석이 두 번 들어가지 않게 합니다.

## 확보·예매·전체 취소에서 저장하는 값

| 동작 | DB 처리 |
| --- | --- |
| 확보 | 회원과 회차를 잠그고 좌석이 해당 관에 속하는지 확인합니다. 모든 좌석이 비어 있으면 확보 한 건과 `HELD` 점유를 함께 저장합니다. |
| 확정 | 회원·회차·확보·좌석과 결제 금액을 확인합니다. 승인 성공 뒤 `bookings`·`booking_seats`를 쓰고 같은 확보의 `HELD`를 `CONFIRMED`로 변경하면서 만료 시각을 비웁니다. |
| 확보 해제 | 기존 확보의 `released_at`을 쓰고 같은 확보의 `HELD` 행만 삭제합니다. |
| 전체 취소 | 본인 예매 한 건의 상태를 `CANCELLED`로 바꾸고, 해당 회차·확보·예매 좌석에 속하는 `CONFIRMED` 행만 삭제합니다. 상태 변경이나 좌석 해제 일부가 실패하면 모두 되돌립니다. |

기존 확정 요청의 결과를 찾을 때는 `member_id`와 `request_key`를 함께 사용합니다. 같은 취소를 재요청하면 저장된 취소 상세를 반환합니다. 두 경로 모두 기존 예매번호와 좌석명·금액을 유지합니다. [예매 DAO](../../cinema/src/main/java/cinema/server/booking/BookingDao.java)

## 빠른예매에서 테이블을 읽는 순서

```mermaid
flowchart LR
    Date["관람일 선택"] --> Showings["screenings<br/>당일 시작 · 현재 편성 회차"]
    Showings --> Movie["movies + auditoriums<br/>영화명 · 상영관명"]
    Showings --> Total["seats<br/>해당 관의 전체 좌석"]
    Showings --> Claimed["seat_claims<br/>해당 회차의 확정 · 만료 전 확보"]
    Total --> Free["전체 좌석 − 점유 좌석"]
    Claimed --> Free
    Movie --> List["빠른예매 회차 목록"]
    Free --> List
```

1관에 좌석이 48개 있고, 특정 회차의 A1은 확정, A2는 임시 확보 중, A3는 조회 시점에 이미 만료됐다면 잔여석은 **48 − 2 = 46석**입니다. 확보 만료 시각과 조회 시각이 같아지는 순간부터 해당 확보는 만료로 봅니다. 회차 자체가 이미 시작했으면 좌석이 남아 있어도 화면에서는 선택을 막습니다. [S03 화면별 인터페이스](../api/client-screens.md#3-빠른예매)

## 시연 데이터와 SQL 재실행

- `CREATE TABLE IF NOT EXISTS`는 같은 이름의 테이블이 이미 있으면 생성을 건너뜁니다. 기존 테이블의 필드나 제약을 바꿀 때는 별도의 변경 SQL이 필요합니다.
- `showtimes.sql`은 1관과 2관을 준비하고, 등록된 모든 상영관에 A~F행과 1~8열의 빠진 좌석을 추가합니다. 실행일 기준 3일 동안 하루 6회차도 준비하며 기준 날짜는 MySQL 세션의 `CURRENT_DATE`입니다.
- 관·좌석·회차의 고유 조건이 이미 일치하면 기존 ID를 유지합니다. 로컬 MySQL의 1관과 2관에서 기존 A1~A4의 ID를 보존한 채 관마다 48석이 됐고, 좌석 추가 구문을 다시 실행해도 중복이 생기지 않았습니다.
- 운영 중인 개발 DB에 좌석 배치만 보충한다면 `showtimes.sql`의 `INSERT INTO seats` 구문만 실행합니다. 전체 파일을 실행하면 아직 없는 날짜의 시연 회차도 추가될 수 있습니다.
- 상영관·좌석·회차 삽입은 `START TRANSACTION`부터 `COMMIT`까지 한 묶음으로 처리합니다. 테이블 생성문은 그 앞에서 실행합니다.
- Workbench의 `cinema` 스키마를 선택하고 `SHOW CREATE TABLE screenings;`를 실행하면 실제 적용된 필드·인덱스·외래키를 확인할 수 있습니다.
- 기본 회차를 옮기거나 삭제한 뒤 `showtimes.sql` 전체를 재실행하면 비워 둔 시간에 기본 회차가 새 번호로 다시 생길 수 있습니다. 편성 변경을 보존하려면 초기 데이터 삽입을 반복하지 않습니다.
- [demo.sql](../../cinema/db/demo.sql)은 별도 시연 DB `cinema_demo_v2`를 준비합니다. 위의 신규 DB 적용 순서에 포함되지 않습니다. 이미 시연 데이터가 있으면 기존 예매를 보존하며 시연 계정 정보를 갱신하는 경로를 사용합니다.

## 관리자 기능과 데이터 보존

### S11~S12 회원가입과 관리자 권한

가입 시 서버는 표시 이름 1~50자와 비밀번호 9~128자를 검사합니다. 회원의 기본 권한은 `CUSTOMER`입니다. [인증 API](../api/auth.md)는 가입 성공 시 회원 번호를 반환하고 이후 로그인 성공 시 세션을 발급합니다. 비밀번호는 해시와 계산에 필요한 값만 저장합니다.

운영 담당자가 최초 관리자의 `members.member_role`을 `ADMIN`으로 지정합니다. 로그인 종류는 서버 메모리에 기록합니다. 관리자 계정도 일반 로그인으로는 관리자 기능을 쓸 수 없습니다. 관리자 요청마다 관리자 로그인 세션과 DB의 현재 권한을 모두 확인하므로 권한을 회수하면 다음 요청부터 거부합니다.

### S13~S14 판매 기간과 상영 편성

- 고객 목록에는 `is_showing = TRUE`이고 오늘이 개봉일 이상이며 종영일 이내인 영화만 표시합니다. 종영일이 비어 있으면 상한이 없습니다. 신규 예매는 현재 편성 중 회차 시작일도 같은 판매 기간에 속해야 합니다. 종영일 23시에 시작해 다음 날 끝나는 회차는 종영일 회차입니다.
- 종영일 단축이나 즉시 종영으로 판매 대상에서 빠질 회차 중 종료 전인 회차에 확정 예매가 있으면 변경을 막습니다. 기존 예매와 취소 기록은 유지합니다.
- 시작한 회차나 확정 예매가 있는 회차는 이동·삭제할 수 없습니다. 서버는 같은 관의 다른 회차와 상영 구간이 겹치는지 다음 날까지 검사합니다. 앞 회차 종료 시각과 뒤 회차 시작 시각이 같으면 허용합니다.
- 삭제하면 `removed_at`을 기록합니다. 관이나 시작 시각을 바꾸면 원본을 같은 방식으로 보관하고 새 번호로 회차를 등록합니다. 관과 시각이 그대로면 기존 번호를 유지합니다. 이전 회차의 임시 확보로 변경된 회차를 확정할 수 없습니다.

### S15~S16 회차 현황과 통계 읽기

| 조회 | 집계 대상 |
| --- | --- |
| 회차별 확정 인원 | 회차별 `bookings.status = 'ACTIVE'` 행의 일반·청소년·경로·우대 합계 |
| 좌석 상태와 잔여석 | 같은 관의 `seats`와 선택 회차의 `seat_claims`. 확정과 만료 전 확보를 잔여석에서 뺌 |
| 누적 관객 수 | `starts_at + runtime_minutes`가 현재 시각 이하인 회차의 `ACTIVE` 예매 인원 합계. 현재 개봉일·종영일·판매 여부로 다시 거르지 않음 |
| 확정 예매 건수와 인원 | `ACTIVE` 예매의 건수와 저장 인원 합계. 상영 예정 회차 포함 |
| 취소 예매 건수 | `CANCELLED` 예매 건수. 편성에서 제외한 회차의 취소도 포함 |

전체·영화별 통계는 기존 영화·회차·예매를 연결해 계산합니다. 영화 목록 정렬에 쓰는 기존 `movies.audience_count`와 운영 통계의 집계 기준을 구분합니다. 인원 집계에서 `booking_seats`를 직접 조인하면 좌석 수만큼 같은 예매가 반복될 수 있으므로 예매 한 건을 기준으로 합산합니다.

[통계 조회 코드](../../cinema/src/main/java/cinema/server/admin/BookingStatsDao.java)는 모든 영화에 예매를 연결하므로 종영작과 예매가 없는 영화도 표시합니다. 누적 관객 수 내림차순으로 정렬하고 동률이면 영화 번호 오름차순으로 정렬합니다.

**집계 예시** · 12월 20일 23시에 시작해 21일 01시에 끝나는 회차에 확정 인원 12명과 취소 1건이 있습니다. 00:59:59까지 이 회차의 누적 관객은 0명이고 01:00:00부터 12명입니다. 이후 종영일을 19일로 앞당겨도 12명은 유지됩니다. 취소 1건은 따로 셉니다. [검증 코드](../../cinema/src/test/java/cinema/server/admin/BookingStatsHistoryCheck.java)
