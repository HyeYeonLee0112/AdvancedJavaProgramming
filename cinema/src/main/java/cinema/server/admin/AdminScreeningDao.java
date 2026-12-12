package cinema.server.admin;

import cinema.dto.admin.ScreeningCard;
import cinema.dto.admin.ScreeningResult.Hall;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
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

    // 현재 편성에 남은 회차만 가져와 교체된 번호의 재사용을 방지함
    ScreeningCard find(Connection connection, long screeningId) throws SQLException {
        // 편집 전과 잠금 대기 후에 같은 번호를 다시 조회함
        String sql = SCREENING_SELECT + " AND s.screening_id = ?";
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, screeningId);
            try (var resultSet = statement.executeQuery()) {
                boolean found = resultSet.next();
                return found ? readCard(resultSet) : null;
            }
        }
    }

    // 빈 시간대에도 항상 존재하는 상영관 행을 먼저 잠금 처리함
    boolean lockHall(Connection connection, long hallId) throws SQLException {
        // 관을 옮길 때는 서비스에서 작은 관 번호부터 호출하며, 같은 관의 다른 편성이 끝날 때까지 대기함
        String sql = """
                SELECT auditorium_id
                FROM auditoriums
                WHERE auditorium_id = ?
                FOR UPDATE
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, hallId);
            try (var resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    // 예매 확정과 편성 변경이 동시에 처리되지 않도록 현재 회차를 잠금 처리함
    boolean lockCurrent(Connection connection, long screeningId) throws SQLException {
        // 기다리는 동안 관리자가 교체하거나 삭제한 회차는 제외함
        String sql = """
                SELECT screening_id
                FROM screenings
                WHERE screening_id = ?
                  AND removed_at IS NULL
                FOR UPDATE
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, screeningId);
            try (var resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    // 잠금 대기 이후의 DB 시각을 기준으로 사용함
    LocalDateTime now(Connection connection) throws SQLException {
        // 서버와 고객 PC의 시계 차이를 피하기 위해 DB 시각을 읽음
        String sql = "SELECT CURRENT_TIMESTAMP";
        try (var statement = connection.prepareStatement(sql);
             var resultSet = statement.executeQuery()) {
            resultSet.next();
            return resultSet.getObject(1, LocalDateTime.class);
        }
    }

    // 새 회차 종료 시각 계산에 사용할 기존 영화의 상영시간을 읽음
    int minutes(Connection connection, long movieId) throws SQLException {
        // 앞에서 잠근 영화의 분 단위 상영시간을 조회함
        String sql = """
                SELECT runtime_minutes
                FROM movies
                WHERE id = ?
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, movieId);
            try (var resultSet = statement.executeQuery()) {
                boolean movieMissing = !resultSet.next();
                if (movieMissing) {
                    throw new SQLException("상영시간을 조회할 영화를 찾을 수 없습니다.");
                }
                return resultSet.getInt("runtime_minutes");
            }
        }
    }

    // 같은 관의 기존 회차와 새 회차가 겹치는지 검사함
    List<ScreeningCard> conflicts(
            Connection connection, long hallId, long exceptScreeningId, LocalDateTime start, LocalDateTime end
    ) throws SQLException {
        // 전날부터 이어진 회차도 검사하고, 한 회차가 끝나는 순간 다음 회차가 시작하면 겹침에서 제외함
        String sql = SCREENING_SELECT + """
                  AND s.auditorium_id = ?
                  AND s.screening_id <> ?
                  AND s.starts_at < ?
                  AND TIMESTAMPADD(MINUTE, m.runtime_minutes, s.starts_at) > ?
                ORDER BY s.starts_at, s.screening_id
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, hallId);
            statement.setLong(2, exceptScreeningId);
            statement.setObject(3, end);
            statement.setObject(4, start);
            return readCards(statement);
        }
    }

    // 원래 회차의 관과 시간을 유지한 채 편성에서 제외함
    boolean archive(Connection connection, long screeningId) throws SQLException {
        // 편집 중 상영이 시작될 수 있어 저장 직전에도 시작 시각을 확인함
        String sql = """
                UPDATE screenings
                SET removed_at = CURRENT_TIMESTAMP
                WHERE screening_id = ?
                  AND removed_at IS NULL
                  AND starts_at > CURRENT_TIMESTAMP
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, screeningId);
            return statement.executeUpdate() == 1;
        }
    }

    // 등록한 회차의 새 번호를 반환하고 시작 시각이 지났으면 0을 반환함
    long insert(Connection connection, long movieId, long hallId, LocalDateTime start)
            throws SQLException {
        // 입력 검사 중 시작 시각이 지났으면 새 행을 저장하지 않음
        String sql = """
                INSERT INTO screenings (movie_id, auditorium_id, starts_at)
                SELECT ?, ?, ?
                WHERE CAST(? AS DATETIME) > CURRENT_TIMESTAMP
                """;
        try (var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, movieId);
            statement.setLong(2, hallId);
            statement.setObject(3, start);
            statement.setObject(4, start);
            boolean startPassed = statement.executeUpdate() == 0;
            if (startPassed) {
                return 0;
            }
            try (var keys = statement.getGeneratedKeys()) {
                boolean missingKey = !keys.next();
                if (missingKey) {
                    throw new SQLException("등록한 회차 번호를 확인할 수 없습니다.");
                }
                return keys.getLong(1);
            }
        }
    }
}
