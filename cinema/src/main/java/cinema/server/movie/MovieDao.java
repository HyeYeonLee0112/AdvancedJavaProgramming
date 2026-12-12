package cinema.server.movie;

import cinema.server.db.DbConnection;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

// MySQL에서 상영작 목록과 선택한 영화의 상세 정보를 읽음.
final class MovieDao {
    // 목록과 상세 쿼리에서 공통으로 읽는 영화 한 편의 기본 정보를 담음
    record MovieRow(
            long movieId, String title, String englishTitle, String searchAlias,
            String genre, String rating, int runtimeMinutes, String posterRef,
            LocalDate releaseDate, boolean rerelease, Long audienceCount, BigDecimal score
    ) {}

    // 상세 조회에서만 읽는 줄거리와 링크를 기본 정보와 함께 전달함
    record DetailRow(MovieRow movie, String synopsis, String officialUrl, String backdropRef) {}

    // 상영작 정보를 표시 순서대로 조회함
    List<MovieRow> listMovies() throws SQLException {
        // 개봉일과 종영일을 포함해 오늘 판매하는 영화만 조회함
        String sql = """
                SELECT id, title, english_title, search_alias, genre, rating,
                       runtime_minutes, poster_ref, release_date, is_rerelease, audience_count, score
                FROM movies
                WHERE is_showing = TRUE
                  AND release_date <= CURRENT_DATE
                  AND (end_date IS NULL OR end_date >= CURRENT_DATE)
                ORDER BY id ASC
                """;

        try (var connection = DbConnection.open();
             var statement = connection.prepareStatement(sql);
             var rows = statement.executeQuery()) {
            List<MovieRow> movies = new ArrayList<>();
            while (rows.next()) {
                movies.add(readMovie(rows));
            }
            return movies;
        }
    }

    // 영화 번호에 해당하는 상영작의 상세 정보를 조회함.
    Optional<DetailRow> getMovie(long movieId) throws SQLException {
        // 예전에 받은 영화 번호로도 판매 기간 밖의 상세를 열 수 없도록 검사함
        String sql = """
                SELECT id, title, english_title, search_alias, genre, rating, runtime_minutes,
                       poster_ref, synopsis, release_date, is_rerelease, audience_count, score, official_url, backdrop_ref
                FROM movies
                WHERE id = ?
                  AND is_showing = TRUE
                  AND release_date <= CURRENT_DATE
                  AND (end_date IS NULL OR end_date >= CURRENT_DATE)
                """;

        try (var connection = DbConnection.open();
             var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, movieId);

            try (var rows = statement.executeQuery()) {
                boolean hasMovie = rows.next();
                if (!hasMovie)
                    return Optional.empty();

                DetailRow movie = new DetailRow(
                        readMovie(rows), rows.getString("synopsis"),
                        rows.getString("official_url"),
                        rows.getString("backdrop_ref"));
                return Optional.of(movie);
            }
        }
    }

    // 목록과 상세에서 공통으로 쓰는 영화 정보를 현재 행에서 읽음.
    private static MovieRow readMovie(ResultSet rows) throws SQLException {
        return new MovieRow(rows.getLong("id"), rows.getString("title"),
                rows.getString("english_title"), rows.getString("search_alias"),
                rows.getString("genre"), rows.getString("rating"), rows.getInt("runtime_minutes"),
                rows.getString("poster_ref"), rows.getObject("release_date", LocalDate.class),
                rows.getBoolean("is_rerelease"), rows.getObject("audience_count", Long.class),
                rows.getBigDecimal("score"));
    }
}
