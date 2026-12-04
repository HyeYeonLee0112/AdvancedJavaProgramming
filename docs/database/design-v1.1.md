# 영화 예매 데이터베이스 설계서

| 문서 정보 | 내용 |
| --- | --- |
| 버전 | v1.1 |
| 변경 일자 | 2026-12-04 |
| 변경 내용 | ERD에 일대일·일대다·다대다 용어와 테이블별 관계 설명을 추가함 |
| 작성자 | Codex |
| 작성 시간 | 2026-12-04 21:16 KST |
| 기준 문서 | [이전 버전 v1.0](design-v1.0.md) |

같은 영화가 1관과 2관에서 동시에 시작해도 예매할 때는 어느 상영관의 어느 회차인지 구분해야 합니다. 영화 정보는 `movies`에 한 번 저장하고, 상영관과 시작 시각은 회차마다 `screenings`에 저장합니다. A1 같은 좌석의 위치는 상영관마다 한 번 정하고, 그 좌석이 특정 회차에서 찼는지는 `seat_claims`로 확인합니다.

| 기준 | 내용 |
| --- | --- |
| 작성일 | 2026-12-04 |
| 대상 | 현재 SQL로 생성하는 회원·영화·상영관·좌석·회차·좌석 점유 테이블 6개 |
| 생성 순서 | 회원은 독립적으로 생성 가능. 영화 SQL을 실행한 뒤 상영 시간표 SQL을 실행 |
| SQL 원본 | [members.sql](../../cinema/db/members.sql) · [movies.sql](../../cinema/db/movies.sql) · [showtimes.sql](../../cinema/db/showtimes.sql) |

## ERD · 테이블 관계

ERD는 테이블 사이에 **한 행이 상대 테이블의 몇 행과 연결되는지** 보여 주는 그림입니다. 아래 그림의 `||`는 정확히 한 건, `o{`는 0건 이상을 뜻합니다. 그림에는 관계를 읽는 데 필요한 주요 필드와 대표 필드를 표시했습니다.

```mermaid
erDiagram
    direction LR
    movies ||..o{ screenings : "상영 회차"
    auditoriums ||..o{ screenings : "상영 일정"
    auditoriums ||..o{ seats : "좌석 배치"
    screenings ||--o{ seat_claims : "회차별 점유"
    seats ||--o{ seat_claims : "좌석별 점유"

    members {
        BIGINT id PK
        VARCHAR email UK
        VARCHAR display_name
    }
    movies {
        BIGINT id PK
        VARCHAR title
        SMALLINT runtime_minutes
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
    }
```

### 일대일·일대다·다대다 읽기

| 관계 | 뜻 | 현재 설계에서 읽는 법 |
| --- | --- | --- |
| **일대일 (1:1)** | 서로 연결되는 행이 양쪽 모두 최대 한 건입니다. | 현재 SQL에는 테이블 간 일대일 관계가 없습니다. |
| **일대다 (1:N)** | 한쪽 행 하나에 반대쪽 행 여러 개가 연결될 수 있습니다. 반대쪽 행 하나는 한쪽의 행 하나에 속합니다. | 영화 한 편에 여러 회차가 생길 수 있고, 회차 한 건은 영화 한 편을 가리킵니다. |
| **다대다 (N:M)** | 양쪽 모두 상대 테이블의 여러 행과 연결될 수 있습니다. | 한 회차에서 여러 좌석이 점유될 수 있고, 한 좌석은 여러 회차에서 각각 점유될 수 있습니다. 각 조합을 `seat_claims`에 저장합니다. |

| 연결 | 관계 | 각 방향으로 읽기 |
| --- | --- | --- |
| `movies` → `screenings` | 일대다 (1:N) | 영화 한 편에 회차가 0개 이상, 회차 한 건에 영화가 정확히 한 편입니다. |
| `auditoriums` → `screenings` | 일대다 (1:N) | 상영관 한 곳에 회차가 0개 이상, 회차 한 건에 상영관이 정확히 한 곳입니다. |
| `auditoriums` → `seats` | 일대다 (1:N) | 상영관 한 곳에 좌석이 0개 이상, 좌석 한 자리는 정확히 한 관에 속합니다. |
| `screenings` → `seat_claims` | 일대다 (1:N) | 회차 한 건에 점유 기록이 0건 이상, 점유 기록 한 건에 회차가 정확히 한 건입니다. |
| `seats` → `seat_claims` | 일대다 (1:N) | 좌석 한 자리에 회차별 점유 기록이 0건 이상, 점유 기록 한 건에 좌석이 정확히 한 자리입니다. |

`screenings`와 `seats` 사이의 **다대다 관계**는 그림에서 `seat_claims`를 향하는 두 개의 일대다 관계로 표현됩니다. 예를 들어 1관 A1은 듄 19시 회차와 최종면접 15시 회차에서 각각 확정될 수 있습니다. 같은 회차에서 A1을 두 번 점유하지 못하게 `(screening_id, seat_id)`를 기본키로 사용합니다.

`seat_claims.auditorium_id`는 회차와 좌석을 연결하는 두 외래키에 공통으로 들어갑니다. 1관 회차에 2관 좌석을 붙이면 DB가 저장을 거절합니다. ERD의 실선은 참조하는 값이 자식 테이블의 기본키에 포함될 때, 점선은 외래키가 자식 테이블의 기본키에 포함되지 않을 때 사용합니다. 관계의 건수는 선 끝의 기호로 읽습니다. `members`는 현재 다른 테이블과 외래키로 연결된 곳이 없습니다.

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
| `is_rerelease` | `BOOLEAN` | 필수 · `FALSE` | 재개봉 표기를 붙일지 결정합니다. 등록 시 생략하면 일반 개봉으로 취급합니다. |
| `official_url` | `VARCHAR(512)` | 필수 · `''` | 공식 영화 정보 페이지를 열 때 쓰는 주소입니다. |
| `backdrop_ref` | `VARCHAR(255)` | 필수 · `''` | 홈 대표 영화에 쓸 가로 배경 이미지의 경로입니다. |
| `is_showing` | `BOOLEAN` | 필수 · `TRUE` | 상영작 목록에 포함할지 결정합니다. 기존 영화 정보를 보존하면서 표시 여부를 바꿀 수 있습니다. |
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

상영관에 설치된 좌석 한 자리가 한 행입니다. 같은 A1도 1관과 2관에서는 서로 다른 좌석입니다. [showtimes.sql](../../cinema/db/showtimes.sql)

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

- `UNIQUE (auditorium_id, starts_at)`는 같은 관에서 같은 시각에 시작하는 일정을 한 건으로 제한합니다. 시작 시각이 다른 두 회차의 상영 중첩 여부는 이 제약만으로 판단할 수 없습니다.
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

| 제약 | 보장하는 규칙 |
| --- | --- |
| `PRIMARY KEY (screening_id, seat_id)` | 같은 회차의 같은 자리에 점유 행을 한 건만 만들 수 있습니다. 다른 회차에서는 같은 자리를 다시 사용할 수 있습니다. |
| `FOREIGN KEY (auditorium_id, screening_id)` | 관 번호와 회차 번호의 조합이 `screenings`에 실제로 있어야 합니다. |
| `FOREIGN KEY (auditorium_id, seat_id)` | 같은 관 번호와 좌석 번호의 조합이 `seats`에도 있어야 합니다. 위 외래키와 함께 1관 시간표에 2관 좌석을 잘못 붙이는 입력을 막습니다. |
| `CHECK` | `HELD`는 만료 시각이 있어야 하고, `CONFIRMED`는 만료 시각이 `NULL`이어야 합니다. |

만료된 확보 행이 DB에 남아 있어도 조회 시점에 만료 시각이 지났으면 잔여석 계산에서 점유로 세지 않습니다. 사용자가 그 자리를 다시 확보하는 저장 처리는 이후 좌석·결제 작업에서 다룹니다. [PRD v1.2](../prd/PRD-v1.2.md)

## 빠른예매에서 테이블을 읽는 순서

```mermaid
flowchart LR
    Date["관람일 선택"] --> Showings["screenings<br/>당일 시작 회차"]
    Showings --> Movie["movies + auditoriums<br/>영화명 · 상영관명"]
    Showings --> Total["seats<br/>해당 관의 전체 좌석"]
    Showings --> Claimed["seat_claims<br/>해당 회차의 확정 · 만료 전 확보"]
    Total --> Free["전체 좌석 − 점유 좌석"]
    Claimed --> Free
    Movie --> List["빠른예매 회차 목록"]
    Free --> List
```

1관에 좌석이 4개 있고, 특정 회차의 A1은 확정, A2는 임시 확보 중, A3는 조회 시점에 이미 만료됐다면 잔여석은 **4 − 2 = 2석**입니다. 확보 만료 시각과 조회 시각이 같아지는 순간부터 해당 확보는 만료로 봅니다. 회차 자체가 이미 시작했으면 좌석이 남아 있어도 화면에서는 선택을 막습니다. [S03 화면별 인터페이스](../api/client-screens.md#3-빠른예매)

## 시연 데이터와 SQL 재실행

- `CREATE TABLE IF NOT EXISTS`는 같은 이름의 테이블이 이미 있으면 생성을 건너뜁니다. 기존 테이블의 필드나 제약을 바꿀 때는 별도의 변경 SQL이 필요합니다.
- `showtimes.sql`은 1관·2관, 각 관 A1~A4, 실행일을 기준으로 3일 동안 하루 6회차를 준비합니다. 날짜는 MySQL 세션의 `CURRENT_DATE`를 사용합니다.
- `ON DUPLICATE KEY UPDATE`는 시연용 관·좌석·회차의 고유 조건이 이미 일치하면 기존 값을 유지합니다. 2026-12-04 로컬 MySQL에서 같은 파일을 두 번 실행했을 때 2관·8석·18회차와 기존 회차 번호가 모두 유지됐습니다. 날짜가 넘어가면 아직 없는 날짜의 회차가 추가될 수 있습니다.
- 상영관·좌석·회차 삽입은 `START TRANSACTION`부터 `COMMIT`까지 한 묶음으로 처리합니다. 테이블 생성문은 그 앞에서 실행합니다.
- Workbench의 `cinema` 스키마를 선택하고 `SHOW CREATE TABLE screenings;`를 실행하면 실제 적용된 필드·인덱스·외래키를 확인할 수 있습니다.

## 이후 예매·결제에서 추가할 관계

`bookings`와 `booking_seats`는 [예매 인터페이스 설계](../api/client-screens.md)에 기록된 예정 테이블입니다. 첫 테이블은 회원과 회차를 예매에 연결하고, 두 번째 테이블은 예매에 포함된 좌석을 기록할 계획입니다. 현재 `seat_claims`에는 회원·예매·임시 확보 묶음을 식별하는 번호가 없으므로, 소유자 검증과 결제 확정·취소에 필요한 연결은 해당 기능을 구현할 때 명세에 추가합니다.
