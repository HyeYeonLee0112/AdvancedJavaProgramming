package cinema.server.admin;

import cinema.dto.admin.ScreeningStatusResult.Status;
import cinema.dto.booking.AudienceCounts;
import cinema.dto.movie.SeatInfo;
import cinema.dto.movie.SeatStatus;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;

// 관리자가 선택한 회차의 확정 인원과 좌석 점유를 같은 시점의 데이터로 조회함
final class ScreeningStatusDao {
    // 편성에서 제외한 회차만 걸러 내고 상영을 마친 회차와 종영작도 조회함
    Status find(Connection connection, long screeningId) throws SQLException {
        // 좌석 수만큼 인원이 중복되지 않도록 확정 예매를 먼저 한 줄로 합산함
        // 해당 회차에 점유 기록이 없는 좌석과 확보 기한이 지난 좌석은 빈자리로 반환함
        String sql = """
                SELECT s.movie_id, m.title, a.auditorium_id, a.name, s.starts_at,
                       TIMESTAMPADD(MINUTE, m.runtime_minutes, s.starts_at) AS ends_at,
                       p.general_total, p.youth_total, p.senior_total, p.preferential_total,
                       t.seat_id, t.seat_row, t.seat_number,
                       CASE
                           WHEN c.claim_state = 'CONFIRMED' THEN 'CONFIRMED'
                           WHEN c.claim_state = 'HELD' AND c.expires_at > CURRENT_TIMESTAMP THEN 'HELD'
                           ELSE 'AVAILABLE'
                       END AS seat_status
                FROM screenings s
                JOIN movies m ON m.id = s.movie_id
                JOIN auditoriums a ON a.auditorium_id = s.auditorium_id
                JOIN seats t ON t.auditorium_id = s.auditorium_id
                LEFT JOIN seat_claims c ON c.screening_id = s.screening_id
                                       AND c.seat_id = t.seat_id
                CROSS JOIN (
                    SELECT COALESCE(SUM(general_count), 0) AS general_total,
                           COALESCE(SUM(youth_count), 0) AS youth_total,
                           COALESCE(SUM(senior_count), 0) AS senior_total,
                           COALESCE(SUM(preferential_count), 0) AS preferential_total
                    FROM bookings
                    WHERE screening_id = ?
                      AND status = 'ACTIVE'
                ) p
                WHERE s.screening_id = ?
                  AND s.removed_at IS NULL
                ORDER BY t.seat_row, t.seat_number
                """;
        try (var statement = connection.prepareStatement(sql)) {
            // 인원 집계와 좌석 조회에 같은 회차 번호를 사용함
            statement.setLong(1, screeningId);
            statement.setLong(2, screeningId);
            try (var rows = statement.executeQuery()) {
                boolean found = rows.next();
                if (!found) {
                    return null;
                }

                // 모든 좌석에 공통인 회차 정보와 유형별 합계는 첫 행에서 한 번만 읽음
                long movieId = rows.getLong("movie_id");
                String title = rows.getString("title");
                long hallId = rows.getLong("auditorium_id");
                String hall = rows.getString("name");
                var start = rows.getObject("starts_at", LocalDateTime.class);
                var end = rows.getObject("ends_at", LocalDateTime.class);
                var confirmed = new AudienceCounts(rows.getInt("general_total"), rows.getInt("youth_total"),
                        rows.getInt("senior_total"), rows.getInt("preferential_total"));

                // 공통 정보를 읽은 첫 행의 좌석도 빠뜨리지 않도록 먼저 담고 다음 행으로 이동함
                var seats = new ArrayList<SeatInfo>();
                do {
                    var state = SeatStatus.valueOf(rows.getString("seat_status"));
                    seats.add(new SeatInfo(rows.getLong("seat_id"), rows.getString("seat_row"),
                            rows.getInt("seat_number"), state));
                } while (rows.next());
                return new Status(screeningId, movieId, title, hallId, hall, start, end, confirmed, seats);
            }
        }
    }
}
