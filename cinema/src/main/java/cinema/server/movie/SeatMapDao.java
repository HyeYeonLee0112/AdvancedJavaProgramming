package cinema.server.movie;

import cinema.server.db.DbConnection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

// 선택한 회차의 상영관 배치와 그 회차의 현재 좌석 점유를 MySQL에서 읽음
final class SeatMapDao {
    // DB에서 읽은 좌석 위치와 조회 시점의 점유 상태를 보관함
    record SeatRow(long seatId, String row, int number, String status) {}

    // 같은 시점에 조회한 상영 시작 여부와 좌석별 점유 정보를 전달함
    record SeatMap(boolean started, List<SeatRow> seats) {}

    // 상영 중인 영화에 속한 회차의 좌석을 행·열 순으로 조회함
    Optional<SeatMap> getSeatMap(long showtimeId) throws SQLException {
        // 이전 회차 번호로 접근해도 현재 편성과 영화 판매 기간을 확인한 뒤 좌석을 조회함
        // 유효한 임시 확보와 확정 좌석을 구분하고 만료된 점유는 빈 좌석으로 조회함
        String sql = """
                SELECT s.starts_at <= CURRENT_TIMESTAMP AS has_started,
                       t.seat_id, t.seat_row, t.seat_number,
                       CASE
                           WHEN c.claim_state = 'CONFIRMED' THEN 'CONFIRMED'
                           WHEN c.claim_state = 'HELD' AND c.expires_at > CURRENT_TIMESTAMP THEN 'HELD'
                           ELSE 'AVAILABLE'
                       END AS seat_status
                FROM screenings s
                JOIN movies m ON m.id = s.movie_id
                  AND s.removed_at IS NULL
                  AND m.is_showing = TRUE
                  AND m.release_date <= CURRENT_DATE
                  AND (m.end_date IS NULL OR m.end_date >= CURRENT_DATE)
                  AND DATE(s.starts_at) >= m.release_date
                  AND (m.end_date IS NULL OR DATE(s.starts_at) <= m.end_date)
                JOIN seats t ON t.auditorium_id = s.auditorium_id
                LEFT JOIN seat_claims c ON c.screening_id = s.screening_id AND c.seat_id = t.seat_id
                WHERE s.screening_id = ?
                ORDER BY t.seat_row, t.seat_number
                """;

        try (var connection = DbConnection.open();
             var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, showtimeId);
            try (var rows = statement.executeQuery()) {
                boolean hasSeatRows = rows.next();
                if (!hasSeatRows) {
                    return Optional.empty();
                }
                boolean hasStarted = rows.getBoolean("has_started");

                List<SeatRow> seats = new ArrayList<>();
                do {
                    seats.add(new SeatRow(rows.getLong("seat_id"), rows.getString("seat_row"),
                            rows.getInt("seat_number"), rows.getString("seat_status")));
                } while (rows.next());
                return Optional.of(new SeatMap(hasStarted, seats));
            }
        }
    }
}
