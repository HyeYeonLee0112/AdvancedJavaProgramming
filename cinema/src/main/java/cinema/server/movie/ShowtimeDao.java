package cinema.server.movie;

import cinema.dto.movie.ShowtimeQuery;
import cinema.server.db.DbConnection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

// 선택한 관람일의 회차와 조회 시점에 남아 있는 좌석 수를 읽음
final class ShowtimeDao {
    // 서비스가 마감·매진 여부를 결정할 수 있도록 회차와 좌석 집계값을 전달함
    record ShowtimeRow(
            long showtimeId, long movieId, String title, String auditoriumName,
            LocalDateTime startsAt, LocalDateTime endsAt, boolean started, int totalSeats, int occupiedSeats
    ) {}

    // 선택한 날짜의 회차를 시작 시각과 회차 번호 순으로 조회함
    List<ShowtimeRow> listShowtimes(ShowtimeQuery query) throws SQLException {
        // 현재 편성 중 오늘 판매 가능하고 상영 기간 안에 시작하는 회차만 조회함
        // 조회 시점에 확정됐거나 아직 확보 시간이 남아 있는 좌석만 점유 수에 포함함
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
                  AND s.removed_at IS NULL
                  AND m.is_showing = TRUE
                  AND m.release_date <= CURRENT_DATE
                  AND (m.end_date IS NULL OR m.end_date >= CURRENT_DATE)
                  AND DATE(s.starts_at) >= m.release_date
                  AND (m.end_date IS NULL OR DATE(s.starts_at) <= m.end_date)
                JOIN auditoriums a ON a.auditorium_id = s.auditorium_id
                WHERE s.starts_at >= ?
                  AND s.starts_at < ?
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
                List<ShowtimeRow> showtimes = new ArrayList<>();
                while (rows.next()) {
                    showtimes.add(readShowtime(rows));
                }
                return showtimes;
            }
        }
    }

    // 조회한 한 행에서 DB 기준 상영 시작 여부와 좌석 수를 읽어 반환함
    private static ShowtimeRow readShowtime(ResultSet rows) throws SQLException {
        return new ShowtimeRow(rows.getLong("screening_id"), rows.getLong("movie_id"),
                rows.getString("title"), rows.getString("name"),
                rows.getObject("starts_at", LocalDateTime.class),
                rows.getObject("ends_at", LocalDateTime.class), rows.getBoolean("has_started"),
                rows.getInt("total_seats"), rows.getInt("occupied_seats"));
    }
}
