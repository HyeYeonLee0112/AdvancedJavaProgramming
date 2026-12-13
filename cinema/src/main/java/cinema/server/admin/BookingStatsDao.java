package cinema.server.admin;

import cinema.dto.admin.BookingStatsResult.Counts;
import cinema.dto.admin.BookingStatsResult.MovieRow;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

// 예매 한 건당 인원을 한 번만 계산해 영화별 누적 관객과 확정·취소 통계를 조회함
final class BookingStatsDao {
    // 누적 관객이 많은 순서로 정렬하고 동률이면 영화 번호가 작은 작품부터 반환함
    List<MovieRow> list(Connection connection) throws SQLException {
        // 좌석별 중복 집계를 피하고 편성에서 제외된 회차의 취소 기록도 포함하기 위해 예매를 기준으로 집계함
        // 누적 관객만 회차 시작일과 종료 시각을 검사하고, 종영작과 예매가 없는 영화도 목록에 포함함
        String sql = """
                WITH tickets AS (
                    SELECT s.movie_id, s.starts_at, b.status,
                           b.general_count + b.youth_count
                           + b.senior_count + b.preferential_count AS people
                    FROM bookings b
                    JOIN screenings s ON s.screening_id = b.screening_id
                )
                SELECT m.id, m.title,
                       SUM(CASE
                           WHEN t.status = 'ACTIVE'
                            AND DATE(t.starts_at) >= m.release_date
                            AND (m.end_date IS NULL OR DATE(t.starts_at) <= m.end_date)
                            AND TIMESTAMPADD(MINUTE, m.runtime_minutes, t.starts_at) <= CURRENT_TIMESTAMP
                           THEN t.people ELSE 0
                       END) AS audience,
                       SUM(CASE WHEN t.status = 'ACTIVE' THEN 1 ELSE 0 END) AS active_count,
                       SUM(CASE WHEN t.status = 'ACTIVE' THEN t.people ELSE 0 END) AS active_people,
                       SUM(CASE WHEN t.status = 'CANCELLED' THEN 1 ELSE 0 END) AS cancelled_count
                FROM movies m
                LEFT JOIN tickets t ON t.movie_id = m.id
                GROUP BY m.id, m.title
                ORDER BY audience DESC, m.id ASC
                """;
        var movies = new ArrayList<MovieRow>();
        try (var statement = connection.prepareStatement(sql);
             var rows = statement.executeQuery()) {
            while (rows.next()) {
                var counts = new Counts(rows.getLong("audience"), rows.getLong("active_count"),
                        rows.getLong("active_people"), rows.getLong("cancelled_count"));
                movies.add(new MovieRow(rows.getLong("id"), rows.getString("title"), counts));
            }
        }
        return movies;
    }
}
