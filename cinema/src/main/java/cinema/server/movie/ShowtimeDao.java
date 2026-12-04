package cinema.server.movie;

import cinema.dto.movie.ShowtimeQuery;
import cinema.dto.movie.ShowtimeStatus;
import cinema.dto.movie.ShowtimeSummary;
import cinema.server.db.DbConnection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

// 선택한 관람일의 회차와 조회 시점에 남아 있는 좌석 수를 읽음
final class ShowtimeDao {
    // 선택한 날짜의 회차를 시작 시각과 회차 번호 순으로 조회함
    List<ShowtimeSummary> listShowtimes(ShowtimeQuery query) throws SQLException {
        String sql = """
                SELECT s.screening_id, m.id AS movie_id, m.title, a.name,
                       s.starts_at, TIMESTAMPADD(MINUTE, m.runtime_minutes, s.starts_at) AS ends_at,
                       s.starts_at <= CURRENT_TIMESTAMP AS has_started,
                       (SELECT COUNT(*) FROM seats t
                        WHERE t.auditorium_id = s.auditorium_id) AS total_seats,
                       (SELECT COUNT(*) FROM seat_claims c
                        WHERE c.screening_id = s.screening_id
                          AND (c.claim_state = 'CONFIRMED'
                               OR (c.claim_state = 'HELD' AND c.expires_at > CURRENT_TIMESTAMP))
                       ) AS occupied_seats
                FROM screenings s
                JOIN movies m ON m.id = s.movie_id
                JOIN auditoriums a ON a.auditorium_id = s.auditorium_id
                WHERE m.is_showing = TRUE AND s.starts_at >= ? AND s.starts_at < ?
                """;

        // 특정 영화를 고른 경우에만 영화 번호 조건을 추가함
        boolean hasMovieFilter = query.movieId() != null;
        if (hasMovieFilter) {
            sql += " AND s.movie_id = ?";
        }
        sql += " ORDER BY s.starts_at, s.screening_id";

        try (var connection = DbConnection.open();
             var statement = connection.prepareStatement(sql)) {
            statement.setObject(1, query.date().atStartOfDay());
            statement.setObject(2, query.date().plusDays(1).atStartOfDay());
            if (hasMovieFilter) {
                statement.setLong(3, query.movieId());
            }
            try (var rows = statement.executeQuery()) {
                List<ShowtimeSummary> showtimes = new ArrayList<>();
                while (rows.next()) {
                    showtimes.add(readSummary(rows));
                }
                return showtimes;
            }
        }
    }

    // 상영이 이미 시작됐으면 빈 좌석이 있어도 좌석 선택을 마감함
    private static ShowtimeSummary readSummary(ResultSet rows) throws SQLException {
        int total = rows.getInt("total_seats");
        int remaining = total - rows.getInt("occupied_seats");

        boolean hasStarted = rows.getBoolean("has_started");
        boolean isSoldOut = remaining == 0;
        ShowtimeStatus status = ShowtimeStatus.AVAILABLE;
        if (hasStarted) {
            status = ShowtimeStatus.CLOSED;
        } else if (isSoldOut) {
            status = ShowtimeStatus.SOLD_OUT;
        }

        return new ShowtimeSummary(rows.getLong("screening_id"), rows.getLong("movie_id"),
                rows.getString("title"), rows.getString("name"),
                rows.getObject("starts_at", LocalDateTime.class),
                rows.getObject("ends_at", LocalDateTime.class), total, remaining, status);
    }
}
