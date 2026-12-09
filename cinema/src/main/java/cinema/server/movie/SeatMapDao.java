package cinema.server.movie;

import cinema.dto.movie.SeatInfo;
import cinema.dto.movie.SeatMapErrorCode;
import cinema.dto.movie.SeatMapResult;
import cinema.dto.movie.SeatStatus;
import cinema.server.db.DbConnection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

// 선택한 회차의 상영관 배치와 그 회차의 현재 좌석 점유를 MySQL에서 읽음
final class SeatMapDao {
    // 회차 확인과 좌석 조회를 한 쿼리에서 처리하고 조회 시각을 기준으로 상태를 판정함
    SeatMapResult getSeatMap(long showtimeId) throws SQLException {
        String sql = """
                SELECT s.starts_at <= CURRENT_TIMESTAMP AS has_started,
                       t.seat_id, t.seat_row, t.seat_number,
                       CASE
                           WHEN c.claim_state = 'CONFIRMED' THEN 'CONFIRMED'
                           WHEN c.claim_state = 'HELD' AND c.expires_at > CURRENT_TIMESTAMP THEN 'HELD'
                           ELSE 'AVAILABLE'
                       END AS seat_status
                FROM screenings s
                JOIN movies m ON m.id = s.movie_id AND m.is_showing = TRUE
                JOIN seats t ON t.auditorium_id = s.auditorium_id
                LEFT JOIN seat_claims c ON c.screening_id = s.screening_id AND c.seat_id = t.seat_id
                WHERE s.screening_id = ?
                ORDER BY t.seat_row, t.seat_number
                """;

        try (var connection = DbConnection.open();
             var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, showtimeId);
            try (var rows = statement.executeQuery()) {
                // 종영 영화의 회차는 조회 대상에서 제외하고 없는 회차와 동일하게 처리함
                boolean hasSeatRows = rows.next();
                if (!hasSeatRows) {
                    return SeatMapResult.failure(SeatMapErrorCode.SHOWTIME_NOT_FOUND);
                }
                boolean hasStarted = rows.getBoolean("has_started");
                if (hasStarted) {
                    return SeatMapResult.failure(SeatMapErrorCode.SHOWTIME_CLOSED);
                }

                List<SeatInfo> seats = new ArrayList<>();
                do {
                    seats.add(new SeatInfo(rows.getLong("seat_id"), rows.getString("seat_row"),
                            rows.getInt("seat_number"), SeatStatus.valueOf(rows.getString("seat_status"))));
                } while (rows.next());
                return new SeatMapResult(true, seats, null);
            }
        }
    }
}
