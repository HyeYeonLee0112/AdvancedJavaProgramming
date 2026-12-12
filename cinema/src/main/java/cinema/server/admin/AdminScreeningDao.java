package cinema.server.admin;

import cinema.dto.admin.ScreeningCard;
import cinema.dto.admin.ScreeningResult.Hall;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

// 서비스가 전달한 연결로 상영 시간표를 조회하고 편성 변경에 필요한 잠금·시간 검사·회차 보관과 추가를 수행함
final class AdminScreeningDao {
    // 편성에서 제외한 회차만 걸러내고 판매 중지작과 이미 시작한 회차도 관리자가 확인할 수 있게 조회함
    private static final String SCREENING_SELECT = """
            SELECT s.screening_id, s.movie_id, m.title, a.auditorium_id,
                   a.name, s.starts_at,
                   TIMESTAMPADD(MINUTE, m.runtime_minutes, s.starts_at) AS ends_at,
                   s.starts_at <= CURRENT_TIMESTAMP AS started,
                   EXISTS (
                       SELECT 1
                       FROM bookings b
                       WHERE b.screening_id = s.screening_id
                         AND b.status = 'ACTIVE'
                   ) AS booked
            FROM screenings s
            JOIN movies m ON m.id = s.movie_id
            JOIN auditoriums a ON a.auditorium_id = s.auditorium_id
            WHERE s.removed_at IS NULL
            """;

    // 비어 있는 관도 편성할 수 있도록 모든 상영관을 읽음
    List<Hall> halls(Connection connection) throws SQLException {
        // 실제 상영관 번호와 표시 이름을 함께 조회함
        String sql = """
                SELECT auditorium_id, name
                FROM auditoriums
                ORDER BY auditorium_id
                """;
        List<Hall> result = new ArrayList<>();
        try (var statement = connection.prepareStatement(sql);
             var resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                result.add(new Hall(resultSet.getLong("auditorium_id"), resultSet.getString("name")));
            }
        }
        return result;
    }

    // SQL 결과 한 행을 시간표 카드로 변환함
    private ScreeningCard readCard(ResultSet resultSet) throws SQLException {
        return new ScreeningCard(
                resultSet.getLong("screening_id"), resultSet.getLong("movie_id"),
                resultSet.getString("title"), resultSet.getLong("auditorium_id"), resultSet.getString("name"),
                resultSet.getObject("starts_at", LocalDateTime.class),
                resultSet.getObject("ends_at", LocalDateTime.class),
                resultSet.getBoolean("started"), resultSet.getBoolean("booked")
        );
    }

    // 결과가 없으면 빈 카드 목록을 반환함
    private List<ScreeningCard> readCards(PreparedStatement statement) throws SQLException {
        List<ScreeningCard> cards = new ArrayList<>();
        try (var resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                cards.add(readCard(resultSet));
            }
        }
        return cards;
    }

    // 선택한 날짜에 시작하는 회차만 시간순으로 읽음
    List<ScreeningCard> day(Connection connection, LocalDate date) throws SQLException {
        // 다음 날 자정은 다음 날짜의 목록에만 포함함
        String sql = SCREENING_SELECT + """
                  AND s.starts_at >= ?
                  AND s.starts_at < ?
                ORDER BY s.starts_at, s.screening_id
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setObject(1, date.atStartOfDay());
            statement.setObject(2, date.plusDays(1).atStartOfDay());
            return readCards(statement);
        }
    }
}
