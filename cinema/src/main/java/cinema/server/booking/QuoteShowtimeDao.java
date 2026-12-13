package cinema.server.booking;

import cinema.server.db.DbConnection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Optional;

// 요금 계산에 필요한 회차 시작 시각과 마감 여부를 MySQL에서 조회함
final class QuoteShowtimeDao {
    // 상영 시작 시각과 조회 시점의 마감 여부를 전달함
    record ShowtimeForQuote(LocalDateTime startsAt, boolean closed) {}

    // 상영 중인 영화의 회차를 조회하고 MySQL 시각을 기준으로 마감 여부를 판단함
    Optional<ShowtimeForQuote> findForQuote(long showtimeId) throws SQLException {
        // 현재 편성된 회차만 요금을 조회하고 자정을 넘겨 끝나도 시작일로 상영 기간을 확인함
        String sql = """
                SELECT s.starts_at, s.starts_at <= CURRENT_TIMESTAMP AS has_started
                FROM screenings s
                JOIN movies m ON m.id = s.movie_id
                  AND s.removed_at IS NULL
                  AND m.is_showing = TRUE
                  AND m.release_date <= CURRENT_DATE
                  AND (m.end_date IS NULL OR m.end_date >= CURRENT_DATE)
                  AND DATE(s.starts_at) >= m.release_date
                  AND (m.end_date IS NULL OR DATE(s.starts_at) <= m.end_date)
                WHERE s.screening_id = ?
                """;

        try (var connection = DbConnection.open();
             var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, showtimeId);
            try (var rows = statement.executeQuery()) {
                boolean found = rows.next();
                if (!found) {
                    return Optional.empty();
                }
                LocalDateTime startsAt = rows.getObject("starts_at", LocalDateTime.class);
                boolean closed = rows.getBoolean("has_started");
                return Optional.of(new ShowtimeForQuote(startsAt, closed));
            }
        }
    }
}
