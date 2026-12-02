# 홈 영화 목록·상세 조회 직접 구현하기

홈에서 상영작 다섯 편을 보고, 영화 정보를 눌렀을 때 줄거리와 개봉 정보를 확인하는 것이 목표입니다. 현재 프로젝트에는 로그인·회원가입을 주고받는 Java 소켓과 MySQL 연결 코드가 있습니다. 그 연결 방식에 영화 목록과 상세 조회를 하나씩 붙입니다.

```text
Swing 홈 → MovieClient → 소켓 → ServerMain → MovieRequestHandler → MovieDao → MySQL
```

아래 경로는 모두 `AdvancedJavaProgramming` 저장소를 기준으로 합니다. Eclipse에서 Java 파일을 만들 때는 **cinema → src/main/java → 해당 패키지 → New → Class 또는 Record**를 선택하고, 예제 전체를 붙여 넣습니다. 화면 동작은 [홈 기능표](api/client-screens.md#1-홈), 실행 설정은 [로컬 인증 실행 가이드](local-auth-setup.md)를 참고하세요.

## 0. 기존 연결 먼저 확인하기

1. MySQL을 실행한 뒤 Eclipse에서 `DbCheck`를 실행합니다. **MySQL 연결 성공**이 나오면 DB 주소와 계정을 점검한 것입니다.
2. 기존 `ServerMain`과 `ClientMain`을 순서대로 실행해 로그인 화면이 열리는지 확인합니다. 서버 주소는 `127.0.0.1:5100`입니다.
3. 새 Java 파일을 저장할 때마다 Eclipse의 **Problems**를 확인합니다. 소켓까지 추가한 뒤에는 기존 서버를 종료하고 새 코드로 다시 실행합니다.

## 1. 화면과 서버가 주고받을 값 정하기

먼저 무엇을 보낼지 정합니다. 홈에는 제목·등급·장르·상영시간이 필요해서 목록에서는 **요약**을 보냅니다. 상세를 열면 같은 요약에 줄거리와 개봉 정보가 추가됩니다.

| 동작 | 보내는 값 | 받는 값 |
| --- | --- | --- |
| 상영작 목록 | 없음 | 표시 순서대로 정렬된 영화 요약 목록 |
| 영화 상세 | 영화 ID | 요약, 줄거리, 개봉일·재개봉 여부, 공식 링크, 대표 배경 참조값 |

### 1-1. 영화 요약과 상세 자료형

Eclipse에서 `cinema.dto.movie` 패키지를 만듭니다.

**만들기** `cinema/src/main/java/cinema/dto/movie/MovieSummary.java`

**이 파일이 하는 일** 영화 카드와 선택 목록에 필요한 제목, 등급, 상영시간, 포스터 위치를 영화 한 편씩 담습니다. 줄거리와 개봉 정보는 `MovieDetail`이 맡습니다.

`movieId`는 DB의 영화 번호입니다. `toString()`을 제목으로 두면 `JComboBox<MovieSummary>`에서 제목을 보여주고 선택한 객체에서 ID를 꺼낼 수 있습니다.

```java
package cinema.dto.movie;

// 영화 카드와 영화 선택 목록에 필요한 기본 정보를 영화 한 편씩 담음.
public record MovieSummary(
        long movieId, String title, String englishTitle, String searchAlias,
        String genre, String rating, int runtimeMinutes, String posterRef
) {
    // 영화 선택 목록에서 사용할 제목을 반환함.
    @Override
    public String toString() {
        return title;
    }
}
```

**만들기** `cinema/src/main/java/cinema/dto/movie/MovieDetail.java`

**이 파일이 하는 일** 영화 기본 정보에 줄거리, 개봉일, 공식 링크, 대표 배경 위치를 더합니다. 홈의 대표 영화 소개와 영화 정보 창에서 이 값을 사용합니다.

상세 응답에 요약을 포함하므로 표시 이름과 영화 ID를 화면에서 다시 맞춰 볼 수 있습니다. 시안에 없는 영문 제목·별칭·이미지 참조값은 빈 문자열을 사용합니다.

```java
package cinema.dto.movie;

import java.time.LocalDate;

// 대표 영화 소개와 영화 정보 창에 보여 줄 상세 정보를 담음.
public record MovieDetail(
        MovieSummary summary, String synopsis, LocalDate releaseDate, boolean rerelease,
        String officialUrl, String backdropRef
) {
}
```

### 1-2. 성공과 실패 응답

상영작이 한 편도 없으면 **정상적으로 조회한 빈 목록**입니다. 연결이 실패한 경우에도 목록은 비어 있지만, `success=false`와 오류 코드를 전달해 화면이 **다시 조회**를 표시할 수 있도록 합니다.

**만들기** `cinema/src/main/java/cinema/dto/movie/MovieErrorCode.java`

**이 파일이 하는 일** 영화를 불러오지 못한 이유에 공통 이름을 붙입니다. 화면은 이 값을 받아 상황에 맞는 안내를 고릅니다.

Eclipse에서 `cinema.dto.movie`의 **New → Enum**을 선택합니다. 영화 조회에서 사용할 실패 원인을 정합니다.

```java
package cinema.dto.movie;

// 영화 목록과 상세를 불러오지 못한 이유를 공통 이름으로 정함.
public enum MovieErrorCode {
    INVALID_INPUT,
    MOVIE_NOT_FOUND,
    SERVER_ERROR,
    NETWORK_ERROR,
    REQUEST_TIMEOUT
}
```

**만들기** `cinema/src/main/java/cinema/dto/movie/MovieListResult.java`

**이 파일이 하는 일** 상영작 목록을 조회한 결과를 담습니다. 화면이 상영작 0편과 연결 실패를 구분할 수 있도록 성공 여부와 오류 코드를 함께 전달합니다.

`List.copyOf()`로 목록을 복사합니다. 화면에서 선택 상태를 다루다가 응답 목록이 바뀌는 일을 막을 수 있습니다.

성공 응답과 실패 응답을 나눠 검사합니다. 각 조건은 괄호로 묶고, 두 조건을 검사할 때는 줄을 나눕니다. 결과가 응답 규칙에 맞으면 생성자가 끝까지 실행되어 응답 객체가 만들어집니다.

```java
package cinema.dto.movie;

import java.util.List;

// 상영작 목록과 조회에 실패한 이유를 화면에 전달함.
public record MovieListResult(boolean success, List<MovieSummary> movies, MovieErrorCode errorCode) {
    public MovieListResult {
        movies = List.copyOf(movies);

        // 성공·실패 규칙에 어긋나는지 검사한 결과를 담음.
        boolean isInvalidResponse;
        if (success) {
            // 성공이면 오류 코드가 비어 있어야 함.
            isInvalidResponse = (errorCode != null);
        } else {
            // 실패이면 오류 코드가 있고 영화 목록은 비어 있어야 함.
            isInvalidResponse = (errorCode == null)
                    || (!movies.isEmpty());
        }

        if (isInvalidResponse) {
            throw new IllegalArgumentException("영화 목록과 오류 코드가 조회 결과에 맞지 않습니다.");
        }
    }
}
```

**만들기** `cinema/src/main/java/cinema/dto/movie/MovieDetailResult.java`

**이 파일이 하는 일** 선택한 영화 한 편의 조회 결과를 담습니다. 성공하면 영화 상세를 넘기고, 실패하면 영화 없음이나 연결 실패 같은 이유를 넘깁니다.

성공이면 상세가 하나 있고, 실패이면 상세 대신 오류 코드가 있습니다. 두 값이 섞인 결과는 생성할 때 바로 확인합니다.

```java
package cinema.dto.movie;

// 영화 한 편의 상세 조회 결과와 실패 이유를 담음.
public record MovieDetailResult(boolean success, MovieDetail movie, MovieErrorCode errorCode) {
    public MovieDetailResult {
        // 성공·실패 규칙에 어긋나는지 검사한 결과를 담음.
        boolean isInvalidResponse;
        if (success) {
            // 성공이면 영화 상세가 있고 오류 코드는 비어 있어야 함.
            isInvalidResponse = (movie == null)
                    || (errorCode != null);
        } else {
            // 실패이면 영화 상세는 비어 있고 오류 코드가 있어야 함.
            isInvalidResponse = (movie != null)
                    || (errorCode == null);
        }

        if (isInvalidResponse) {
            throw new IllegalArgumentException("영화 상세와 오류 코드가 조회 결과에 맞지 않습니다.");
        }
    }
}
```

### 1-3. 화면이 호출할 인터페이스

**만들기** `cinema/src/main/java/cinema/client/transport/MovieClient.java`

**이 파일이 하는 일** 화면이 영화 목록이나 상세를 달라고 요청할 때 사용할 두 메서드를 정합니다. 화면은 같은 메서드로 서버 응답과 테스트용 응답을 모두 받을 수 있습니다.

Eclipse에서 `cinema.client.transport`의 **New → Interface**를 선택합니다. 화면은 이 두 메서드를 호출하도록 만들면 서버 연결이 준비되기 전에도 예제 데이터를 붙여 개발할 수 있습니다.

```java
package cinema.client.transport;

import cinema.dto.movie.MovieDetailResult;
import cinema.dto.movie.MovieListResult;

// 화면이 영화 목록과 상세를 요청할 때 사용할 메서드를 정함.
public interface MovieClient {
    // 표시 순서대로 정렬한 상영작 목록을 반환함.
    MovieListResult listMovies();

    // 선택한 상영작의 상세 정보를 반환함.
    MovieDetailResult getMovie(long movieId);
}
```

**확인** DTO와 인터페이스를 저장하고 Eclipse **Problems**에 새 오류가 없는지 확인합니다. 여기까지는 반환 형식이 정해진 단계입니다.

## 2. Workbench에서 영화 데이터 준비하기

### 2-1. 테이블과 영화 5편 넣기

**만들기** `cinema/db/movies.sql`

**이 파일이 하는 일** MySQL에 영화 정보를 저장할 테이블을 만들고, 시안의 영화 다섯 편을 입력합니다. 같은 파일을 다시 실행하면 해당 영화의 정보가 갱신됩니다.

Workbench에서 로컬 DB 관리자 연결을 열고 **SCHEMAS → cinema**를 선택한 다음 아래 SQL을 실행합니다. 기존 앱 계정 `cinema_app`은 Java 서버의 조회에 사용합니다. 실행 후 이 파일로 저장해 팀원도 같은 데이터를 넣을 수 있게 합니다.

```sql
-- 영화 테이블을 만들고 화면 확인에 쓸 영화 다섯 편을 저장함.
CREATE TABLE IF NOT EXISTS movies (
    id BIGINT NOT NULL AUTO_INCREMENT,
    title VARCHAR(160) NOT NULL,
    english_title VARCHAR(160) NOT NULL DEFAULT '',
    search_alias VARCHAR(160) NOT NULL DEFAULT '',
    genre VARCHAR(40) NOT NULL,
    rating VARCHAR(30) NOT NULL,
    runtime_minutes SMALLINT UNSIGNED NOT NULL,
    poster_ref VARCHAR(255) NOT NULL DEFAULT '',
    synopsis VARCHAR(1500) NOT NULL,
    release_date DATE NOT NULL,
    is_rerelease BOOLEAN NOT NULL DEFAULT FALSE,
    official_url VARCHAR(512) NOT NULL DEFAULT '',
    backdrop_ref VARCHAR(255) NOT NULL DEFAULT '',
    is_showing BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

INSERT INTO movies (
    id, title, english_title, search_alias, genre, rating, runtime_minutes, poster_ref,
    synopsis, release_date, is_rerelease, official_url, backdrop_ref, is_showing
) VALUES
    (1, '듄', 'DUNE', '', 'SF', '12세 이상', 155, '/movies/dune.jpg', '사막 행성 아라키스로 향한 폴 아트레이데스가 거대한 권력 다툼과 자신의 운명에 맞서는 SF 영화입니다.', '2026-11-11', TRUE, 'https://cgv.co.kr/cnm/cgvChart/movieChart/84945', '/movies/dune-hero.jpg', TRUE),
    (2, '극장판 치이카와: 인어 섬의 비밀', '', 'CHIIKAWA', '애니메이션', '전체 관람가', 99, '/movies/chiikawa.jpg', '수상한 초대장을 받은 치이카와와 친구들이 낯선 섬으로 향하며 벌어지는 모험을 그린 애니메이션입니다.', '2026-09-30', FALSE, 'https://cgv.co.kr/cnm/cgvChart/movieChart/30001367', '', TRUE),
    (3, '폴2: 데드포인트', 'FALL 2: DEADPOINT', '', '스릴러', '15세 이상', 98, '/movies/fall2.jpg', '해발 3,300미터의 위험한 산을 배경으로, 극한의 높이에서 살아남으려는 인물들의 사투를 그린 스릴러입니다.', '2026-11-11', FALSE, 'https://cgv.co.kr/cnm/cgvChart/movieChart/30001322', '', TRUE),
    (4, '최종면접', '', '', '미스터리', '15세 이상', 107, '/movies/final-interview.jpg', '한 명의 합격자를 가려야 하는 최종면접에서 지원자들의 숨겨진 비밀이 드러나는 미스터리 영화입니다.', '2026-11-04', FALSE, 'https://cgv.co.kr/cnm/cgvChart/movieChart/30001550', '', TRUE),
    (5, '라라랜드', 'LA LA LAND', '', '뮤지컬', '12세 이상', 128, '/movies/lalaland.jpg', '재즈 연주자 세바스찬과 배우 지망생 미아가 서로의 꿈과 사랑을 함께 그려 가는 뮤지컬 영화입니다.', '2026-11-11', TRUE, 'https://cgv.co.kr/cnm/cgvChart/movieChart/79273', '', TRUE)
AS seed
ON DUPLICATE KEY UPDATE
    title = seed.title,
    english_title = seed.english_title,
    search_alias = seed.search_alias,
    genre = seed.genre,
    rating = seed.rating,
    runtime_minutes = seed.runtime_minutes,
    poster_ref = seed.poster_ref,
    synopsis = seed.synopsis,
    release_date = seed.release_date,
    is_rerelease = seed.is_rerelease,
    official_url = seed.official_url,
    backdrop_ref = seed.backdrop_ref,
    is_showing = seed.is_showing;
```

`is_showing`은 목록에 포함할지 결정하는 값입니다. 화면의 기본순은 영화 ID 오름차순입니다. 예제의 영화 ID는 1~5로 고정돼 있고, 같은 SQL을 다시 실행하면 그 ID의 시연 데이터를 갱신합니다.

이전 SQL로 테이블을 만든 경우 `SHOW COLUMNS FROM cinema.movies LIKE 'display_order';`로 열이 있는지 확인합니다. 결과가 있으면 `ALTER TABLE cinema.movies DROP COLUMN display_order;`를 한 번 실행한 뒤 새 SQL을 실행합니다.

**확인** SQL을 두 번 실행하고 아래 조회에서 **듄 → 극장판 치이카와: 인어 섬의 비밀 → 폴2: 데드포인트 → 최종면접 → 라라랜드**가 한 번씩 나오는지 확인합니다.

```sql
SELECT id, title
FROM cinema.movies
WHERE is_showing = TRUE
ORDER BY id ASC;
```

### 2-2. 서버에서 영화 테이블 조회하기

**만들기** `cinema/src/main/java/cinema/server/movie/MovieDao.java`

**이 파일이 하는 일** MySQL에서 상영작 목록을 순서대로 읽거나, 영화 번호로 상세 정보 한 건을 찾습니다. 읽은 값을 `MovieRequestHandler`에 넘깁니다.

`cinema.server.movie` 패키지를 만듭니다. 목록은 상영작을 정렬해 읽고, 상세는 `WHERE id = ?`의 물음표에 선택한 영화 번호를 넣어 한 행을 읽습니다. DB는 기존 `DbConnection.open()`으로 연결합니다. [JDBC 연결과 결과 읽기](server/learning/java-jdbc-basics.md)

```java
package cinema.server.movie;

import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieSummary;
import cinema.server.db.DbConnection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

// MySQL에서 상영작 목록과 선택한 영화의 상세 정보를 읽음.
final class MovieDao {
    // 상영작 정보를 표시 순서대로 조회함.
    List<MovieSummary> listMovies() throws SQLException {
        String sql = """
                SELECT id, title, english_title, search_alias, genre, rating,
                       runtime_minutes, poster_ref
                FROM movies
                WHERE is_showing = TRUE
                ORDER BY id ASC
                """;

        try (var connection = DbConnection.open();
             var statement = connection.prepareStatement(sql);
             var rows = statement.executeQuery()) {
            List<MovieSummary> movies = new ArrayList<>();
            while (rows.next()) {
                movies.add(readSummary(rows));
            }
            return movies;
        }
    }

    // 영화 번호에 해당하는 상영작의 상세 정보를 조회함.
    Optional<MovieDetail> getMovie(long movieId) throws SQLException {
        String sql = """
                SELECT id, title, english_title, search_alias, genre, rating, runtime_minutes,
                       poster_ref, synopsis, release_date, is_rerelease, official_url, backdrop_ref
                FROM movies
                WHERE id = ? AND is_showing = TRUE
                """;

        try (var connection = DbConnection.open();
             var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, movieId);

            try (var rows = statement.executeQuery()) {
                boolean hasMovie = rows.next();
                if (!hasMovie) {
                    return Optional.empty();
                }
                MovieDetail movie = new MovieDetail(
                        readSummary(rows), rows.getString("synopsis"),
                        rows.getObject("release_date", LocalDate.class),
                        rows.getBoolean("is_rerelease"), rows.getString("official_url"),
                        rows.getString("backdrop_ref"));
                return Optional.of(movie);
            }
        }
    }

    // 목록과 상세에서 공통으로 쓰는 영화 정보를 현재 행에서 읽음.
    private static MovieSummary readSummary(ResultSet rows) throws SQLException {
        return new MovieSummary(rows.getLong("id"), rows.getString("title"),
                rows.getString("english_title"), rows.getString("search_alias"),
                rows.getString("genre"), rows.getString("rating"), rows.getInt("runtime_minutes"),
                rows.getString("poster_ref"));
    }
}
```

## 3. 소켓 서버가 영화 요청에 응답하게 하기

요청은 항상 명령으로 시작합니다. 서버가 목록이라면 바로 조회하고, 상세라면 뒤에 오는 영화 ID를 읽고 조회합니다.

```text
LIST_MOVIES           → 성공 여부 → 영화 수와 각 영화 요약 또는 오류 코드
GET_MOVIE  → 영화 ID  → 성공 여부 → 영화 상세 또는 오류 코드
```

### 3-1. 양쪽이 같은 순서로 읽고 쓰기

**만들기** `cinema/src/main/java/cinema/protocol/MovieProtocol.java`

**이 파일이 하는 일** 영화 ID, 제목, 날짜 같은 값을 소켓으로 어떤 순서에 어떤 형태로 보낼지 정합니다. 서버와 클라이언트가 같은 규칙으로 읽고 씁니다.

`cinema.protocol` 패키지를 만듭니다. 예를 들어 서버에서 ID를 `writeLong()`으로 썼으면 클라이언트도 먼저 `readLong()`으로 읽습니다. 날짜는 `long`으로 보낸 뒤 다시 `LocalDate`로 바꿉니다.

```java
package cinema.protocol;

import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieSummary;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.LocalDate;

// 서버와 클라이언트가 영화 정보를 같은 순서와 자료형으로 쓰고 읽게 함.
public final class MovieProtocol {
    public static final String LIST_MOVIES = "LIST_MOVIES";
    public static final String GET_MOVIE = "GET_MOVIE";

    private MovieProtocol() {
    }

    // 영화 요약을 규격 순서대로 씀.
    public static void writeSummary(DataOutputStream output, MovieSummary movie) throws IOException {
        output.writeLong(movie.movieId());
        output.writeUTF(movie.title());
        output.writeUTF(movie.englishTitle());
        output.writeUTF(movie.searchAlias());
        output.writeUTF(movie.genre());
        output.writeUTF(movie.rating());
        output.writeInt(movie.runtimeMinutes());
        output.writeUTF(movie.posterRef());
    }

    // 영화 요약 필드를 규격 순서대로 읽음.
    public static MovieSummary readSummary(DataInputStream input) throws IOException {
        long movieId = input.readLong();
        String title = input.readUTF();
        String englishTitle = input.readUTF();
        String searchAlias = input.readUTF();
        String genre = input.readUTF();
        String rating = input.readUTF();
        int runtimeMinutes = input.readInt();
        String posterRef = input.readUTF();
        return new MovieSummary(movieId, title, englishTitle, searchAlias, genre, rating, runtimeMinutes, posterRef);
    }

    // 요약에 줄거리·개봉 정보·이미지 참조값을 이어 씀.
    public static void writeDetail(DataOutputStream output, MovieDetail movie) throws IOException {
        writeSummary(output, movie.summary());
        output.writeUTF(movie.synopsis());
        output.writeLong(movie.releaseDate().toEpochDay());
        output.writeBoolean(movie.rerelease());
        output.writeUTF(movie.officialUrl());
        output.writeUTF(movie.backdropRef());
    }

    // 요약과 추가 정보를 읽어 상세 응답을 구성함.
    public static MovieDetail readDetail(DataInputStream input) throws IOException {
        MovieSummary summary = readSummary(input);
        String synopsis = input.readUTF();
        LocalDate releaseDate = LocalDate.ofEpochDay(input.readLong());
        boolean rerelease = input.readBoolean();
        String officialUrl = input.readUTF();
        String backdropRef = input.readUTF();
        return new MovieDetail(summary, synopsis, releaseDate, rerelease, officialUrl, backdropRef);
    }
}
```

### 3-2. 조회 결과를 응답으로 보내기

**만들기** `cinema/src/main/java/cinema/server/movie/MovieRequestHandler.java`

**이 파일이 하는 일** 영화 요청에 필요한 번호를 확인하고, `MovieDao`에 조회를 맡깁니다. 조회가 끝나면 결과나 실패 이유를 소켓으로 보냅니다.

상세 요청에서 ID가 0 이하이면 DB를 열기 전에 `INVALID_INPUT`을 보냅니다. 유효한 번호로 현재 상영작을 찾지 못하면 `MOVIE_NOT_FOUND`, DB 접속이나 SQL 실행에 실패하면 `SERVER_ERROR`를 보냅니다.

```java
package cinema.server.movie;

import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieErrorCode;
import cinema.dto.movie.MovieSummary;
import cinema.protocol.MovieProtocol;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.sql.SQLException;
import java.util.List;

// 영화 요청을 확인하고 DB 조회 결과나 실패 이유를 소켓으로 보냄.
public final class MovieRequestHandler {
    private final MovieDao movies = new MovieDao();

    // DB 조회를 완료한 뒤 목록 응답의 성공 여부와 데이터 또는 오류를 기록함.
    public void listMovies(DataOutputStream output) throws IOException {
        List<MovieSummary> results;
        try {
            results = movies.listMovies();
        } catch (SQLException | IllegalStateException error) {
            System.err.println("상영작 목록을 조회하지 못했습니다.");
            writeFailure(output, MovieErrorCode.SERVER_ERROR);
            return;
        }

        output.writeBoolean(true);
        output.writeInt(results.size());
        for (MovieSummary movie : results) {
            MovieProtocol.writeSummary(output, movie);
        }
    }

    // 영화 번호를 확인하고 상세 데이터 또는 조회 실패 이유를 기록함.
    public void getMovie(DataInputStream input, DataOutputStream output) throws IOException {
        long movieId = input.readLong();
        boolean isInvalidId = movieId <= 0;
        if (isInvalidId) {
            writeFailure(output, MovieErrorCode.INVALID_INPUT);
            return;
        }

        MovieDetail movie;
        try {
            movie = movies.getMovie(movieId).orElse(null);
        } catch (SQLException | IllegalStateException error) {
            System.err.println("영화 상세를 조회하지 못했습니다.");
            writeFailure(output, MovieErrorCode.SERVER_ERROR);
            return;
        }

        boolean isMovieMissing = movie == null;
        if (isMovieMissing) {
            writeFailure(output, MovieErrorCode.MOVIE_NOT_FOUND);
            return;
        }

        output.writeBoolean(true);
        MovieProtocol.writeDetail(output, movie);
    }

    // 인증 응답과 같은 형식으로 실패 여부와 오류 코드 문자열을 기록함.
    private static void writeFailure(DataOutputStream output, MovieErrorCode error) throws IOException {
        output.writeBoolean(false);
        output.writeUTF(error.name());
    }
}
```

### 3-3. 기존 ServerMain에 영화 명령 두 개 연결하기

**수정하기** `cinema/src/main/java/cinema/server/ServerMain.java`

**이 파일이 하는 일** 서버를 열고 들어온 명령을 읽어 알맞은 처리 코드로 넘깁니다. 영화 목록과 상세 명령은 `MovieRequestHandler`가 맡습니다.

클래스 선언 위 파일 설명을 `// 서버를 열고 요청 종류에 맞는 처리 코드로 넘김.`으로 갱신합니다.

Eclipse에서는 **cinema → src/main/java → cinema.server → ServerMain.java**를 엽니다. 기존 `SIGN_UP`과 `LOGIN` 분기는 그대로 두고 다음 위치에 추가합니다.

1. 파일 위의 `import` 목록에 두 줄을 추가합니다.

   ```java
   import cinema.protocol.MovieProtocol;
   import cinema.server.movie.MovieRequestHandler;
   ```

2. `main()`의 `AuthService authService = new AuthService();` 다음에 추가합니다.

   ```java
   MovieRequestHandler movieHandler = new MovieRequestHandler();
   ```

3. 새 연결을 작업 스레드에 넘기는 줄을 아래처럼 수정합니다.

   ```java
   workers.execute(() -> handle(clientSocket, authService, movieHandler));
   ```

4. `handle()`의 첫 줄을 아래 선언으로 바꿉니다.

   ```java
   private static void handle(Socket clientSocket, AuthService authService,
                              MovieRequestHandler movieHandler) {
   ```

5. `switch (command)`의 로그인 분기 바로 다음에 영화 분기를 추가합니다.

   ```java
   case MovieProtocol.LIST_MOVIES -> movieHandler.listMovies(output);
   case MovieProtocol.GET_MOVIE -> movieHandler.getMovie(input, output);
   ```

**확인** 서버를 다시 실행합니다. 콘솔에 실행 메시지가 뜨고 기존 로그인 화면으로 로그인할 수 있어야 합니다. 영화 응답은 다음 단계의 확인 프로그램에서 요청합니다.

## 4. 클라이언트에서 영화 목록과 상세 요청하기

**만들기** `cinema/src/main/java/cinema/client/transport/SocketMovieClient.java`

**이 파일이 하는 일** 화면이 요청한 영화 조회를 소켓으로 서버에 보내고, 받은 응답을 화면이 쓸 수 있는 값으로 바꿉니다. 연결이 끊기거나 응답이 늦을 때도 화면에 실패 이유를 전달합니다.

`listMovies()`는 명령만 보내고, `getMovie()`는 명령과 영화 ID를 보냅니다. 두 메서드 모두 응답을 읽고 이번 연결을 닫습니다. 서버에 연결할 수 없거나 중간에 끊기면 `NETWORK_ERROR`, 연결이나 읽기 제한 시간이 지나면 `REQUEST_TIMEOUT`입니다.

```java
package cinema.client.transport;

import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieDetailResult;
import cinema.dto.movie.MovieErrorCode;
import cinema.dto.movie.MovieListResult;
import cinema.dto.movie.MovieSummary;
import cinema.protocol.MovieProtocol;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.time.DateTimeException;
import java.util.ArrayList;
import java.util.List;

// 영화 요청을 서버에 보내고 화면에서 사용할 응답으로 바꿈.
public final class SocketMovieClient implements MovieClient {
    private static final InetSocketAddress SERVER_ADDRESS = new InetSocketAddress("127.0.0.1", 5100);
    private static final int CONNECT_TIMEOUT_MILLIS = 2000;
    private static final int READ_TIMEOUT_MILLIS = 5000;

    // 목록 명령을 보내고 영화 개수만큼 요약 정보를 읽음.
    @Override
    public MovieListResult listMovies() {
        try (Socket socket = new Socket()) {
            connect(socket);
            DataOutputStream output = new DataOutputStream(socket.getOutputStream());
            output.writeUTF(MovieProtocol.LIST_MOVIES);
            output.flush();

            DataInputStream input = new DataInputStream(socket.getInputStream());
            boolean success = input.readBoolean();
            if (!success) {
                return listFailure(MovieErrorCode.valueOf(input.readUTF()));
            }

            int count = input.readInt();
            boolean isInvalidCount = count < 0;
            if (isInvalidCount) {
                return listFailure(MovieErrorCode.SERVER_ERROR);
            }
            List<MovieSummary> movies = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                movies.add(MovieProtocol.readSummary(input));
            }
            return new MovieListResult(true, movies, null);
        } catch (SocketTimeoutException timeout) {
            return listFailure(MovieErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return listFailure(MovieErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException error) {
            return listFailure(MovieErrorCode.SERVER_ERROR);
        }
    }

    // 상세 명령 뒤에 영화 번호를 보내고 응답을 읽음.
    @Override
    public MovieDetailResult getMovie(long movieId) {
        boolean isInvalidId = movieId <= 0;
        if (isInvalidId) {
            return detailFailure(MovieErrorCode.INVALID_INPUT);
        }

        try (Socket socket = new Socket()) {
            connect(socket);
            DataOutputStream output = new DataOutputStream(socket.getOutputStream());
            output.writeUTF(MovieProtocol.GET_MOVIE);
            output.writeLong(movieId);
            output.flush();

            DataInputStream input = new DataInputStream(socket.getInputStream());
            boolean success = input.readBoolean();
            if (!success) {
                return detailFailure(MovieErrorCode.valueOf(input.readUTF()));
            }

            MovieDetail movie = MovieProtocol.readDetail(input);
            return new MovieDetailResult(true, movie, null);
        } catch (SocketTimeoutException timeout) {
            return detailFailure(MovieErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return detailFailure(MovieErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException | DateTimeException error) {
            return detailFailure(MovieErrorCode.SERVER_ERROR);
        }
    }

    // 연결과 응답을 기다리는 시간을 별도로 설정함.
    private static void connect(Socket socket) throws IOException {
        socket.connect(SERVER_ADDRESS, CONNECT_TIMEOUT_MILLIS);
        socket.setSoTimeout(READ_TIMEOUT_MILLIS);
    }

    // 목록 요청의 오류를 빈 목록과 함께 반환함.
    private static MovieListResult listFailure(MovieErrorCode error) {
        return new MovieListResult(false, List.of(), error);
    }

    // 상세 정보를 받지 못한 이유를 결과에 담음.
    private static MovieDetailResult detailFailure(MovieErrorCode error) {
        return new MovieDetailResult(false, null, error);
    }
}
```

### 4-1. Swing 화면을 붙이기 전에 콘솔에서 확인하기

**만들기** `cinema/src/main/java/cinema/client/movie/MovieReadCheck.java`

**이 파일이 하는 일** 서버에 영화 목록과 상세를 요청해 응답을 콘솔에 출력합니다. Swing 화면을 연결하기 전에 성공과 실패 응답을 확인하는 실행 파일입니다.

Eclipse에서 `cinema.client.movie` 패키지를 만든 뒤 아래 확인용 클래스를 넣습니다. `ServerMain`을 켜 둔 상태에서 파일을 우클릭해 **Run As → Java Application**을 누릅니다.

```java
package cinema.client.movie;

import cinema.client.transport.MovieClient;
import cinema.client.transport.SocketMovieClient;

// Swing 화면을 연결하기 전에 영화 조회가 되는지 콘솔에서 확인함.
public final class MovieReadCheck {
    // 서버에 목록과 상세를 요청하고 받은 값을 콘솔에 표시함.
    public static void main(String[] args) {
        MovieClient client = new SocketMovieClient();
        var list = client.listMovies();
        boolean isFailed = !list.success();
        if (isFailed) {
            System.out.println(list.errorCode());
            return;
        }

        System.out.println("상영작 " + list.movies().size() + "편");
        for (var movie : list.movies()) {
            System.out.println(movie.movieId() + " " + movie.title());
        }

        boolean hasMovie = !list.movies().isEmpty();
        if (hasMovie) {
            long featuredId = list.movies().getFirst().movieId();
            var detail = client.getMovie(featuredId);
            boolean detailSucceeded = detail.success();
            if (detailSucceeded) {
                System.out.println(detail.movie().synopsis());
            } else {
                System.out.println(detail.errorCode());
            }
        }

        System.out.println("0번 조회 " + client.getMovie(0).errorCode());
        System.out.println("없는 영화 조회 " + client.getMovie(99999L).errorCode());
    }
}
```

**확인** 영화 5편과 듄의 줄거리, `INVALID_INPUT`, `MOVIE_NOT_FOUND`를 순서대로 확인합니다. `ServerMain`을 종료한 뒤 같은 검사를 실행하면 `NETWORK_ERROR`가 출력됩니다.

## 5. 홈 화면에서 연결할 때

### 5-1. 시안의 포스터와 대표 배경 가져오기

**만들기** `cinema/src/main/resources/movies/`

**이 폴더가 하는 일** 영화 다섯 편의 포스터와 듄의 대표 배경을 담는 폴더입니다. `dune-hero.jpg`는 대표 소개에, 나머지 JPEG 다섯 개는 각 영화 카드와 상세 창에 쓰입니다.

시안 HTML에 들어 있는 JPEG 6개를 아래 명령으로 복원합니다. **저장소 루트의 PowerShell**에서 실행하고, 첫 줄의 HTML 위치는 본인 PC에 맞게 지정합니다.

```powershell
$wireframePath = 'C:/Users/이혜연/Downloads/영화예매_와이어프레임.html'
$wireframe = Get-Content -LiteralPath $wireframePath -Encoding utf8 -Raw
$posterMatch = [regex]::Match($wireframe, '(?s)const posterData\s*=\s*(\{.*?\});')
$heroMatch = [regex]::Match($wireframe, "const homeHeroImage='data:image/jpeg;base64,([A-Za-z0-9+/=]+)'")
if (!$posterMatch.Success -or !$heroMatch.Success) {
    throw '포스터와 배경이 포함된 시안 HTML을 선택해 주세요.'
}

$posterData = $posterMatch.Groups[1].Value | ConvertFrom-Json
$movieFolder = Join-Path (Get-Location) 'cinema/src/main/resources/movies'
$null = New-Item -ItemType Directory -Path $movieFolder -Force

foreach ($key in @('dune', 'chiikawa', 'fall2', 'final-interview', 'lalaland')) {
    $encoded = ([string]$posterData.$key) -replace '^data:image/jpeg;base64,', ''
    [IO.File]::WriteAllBytes((Join-Path $movieFolder "$key.jpg"), [Convert]::FromBase64String($encoded))
}
[IO.File]::WriteAllBytes((Join-Path $movieFolder 'dune-hero.jpg'),
    [Convert]::FromBase64String($heroMatch.Groups[1].Value))
```

Eclipse에서 프로젝트를 새로고침합니다. 서버가 `/movies/dune.jpg`를 내려주면 화면에서 `getClass().getResource(summary.posterRef())`로 읽을 수 있습니다.

### 5-2. 예린님과 맞출 화면 동작

- 홈에 진입하면 `SwingWorker`에서 `listMovies()`를 한 번 호출합니다. 성공하면 같은 목록으로 영화 카드와 빠른예매의 영화 선택칸을 채웁니다.
- 목록의 첫 영화 ID로 `getMovie(movieId)`를 호출해 대표 배경과 줄거리를 표시합니다. 대표 영화의 **영화 정보** 버튼에는 이 상세 결과를 재사용합니다.
- 빠른예매에서는 영화 ID와 선택한 `LocalDate`를 상영시간 선택 화면에 전달합니다. 실제 회차 조회는 그 화면을 구현할 때 연결합니다.
- `MovieListResult(true, List.of(), null)`은 **현재 상영작 없음**, `MovieListResult(false, List.of(), MovieErrorCode.NETWORK_ERROR)`는 **다시 조회** 상태로 표시합니다. 화면을 먼저 만들 때 같은 응답을 `MovieClient`의 예제 구현에서 돌려주면 됩니다.

## 완료 확인

| 현상 | 확인할 곳 |
| --- | --- |
| 상영작 5편이 시안 순서로 출력됨 | Workbench의 데이터와 `ORDER BY id ASC` |
| 듄의 줄거리가 출력되고 없는 ID에 오류 코드가 나옴 | 상세 요청에서 보낸 ID와 응답 |
| `SERVER_ERROR` | `DbCheck`의 DB 연결과 Workbench의 `cinema.movies` 테이블 |
| `NETWORK_ERROR` | `ServerMain` 실행 여부와 5100 포트 |
| `REQUEST_TIMEOUT` | 서버와 클라이언트의 읽기·쓰기 순서 및 `flush()` 호출 |
| 영화 조회 뒤에도 기존 로그인이 됨 | 같은 서버에서 로그인 화면을 한 번 실행해 확인 |
