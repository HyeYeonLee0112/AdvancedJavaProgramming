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
                       runtime_minutes, poster_ref, release_date, is_rerelease, audience_count, score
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
                       poster_ref, synopsis, release_date, is_rerelease, audience_count, score, official_url, backdrop_ref
                FROM movies
                WHERE id = ? AND is_showing = TRUE
                """;

        try (var connection = DbConnection.open();
             var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, movieId);

            try (var rows = statement.executeQuery()) {
                boolean hasMovie = rows.next();
                if (!hasMovie)
                    return Optional.empty();

                MovieDetail movie = new MovieDetail(
                        readSummary(rows), rows.getString("synopsis"),
                        rows.getString("official_url"),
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
                rows.getString("poster_ref"), rows.getObject("release_date", LocalDate.class),
                rows.getBoolean("is_rerelease"), rows.getObject("audience_count", Long.class),
                rows.getBigDecimal("score"));
    }
}