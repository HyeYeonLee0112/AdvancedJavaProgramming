package cinema.server.booking;

import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.SeatHoldRequest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

// 호출자가 전달한 DB 연결로 회원·회차를 잠그고 좌석 확보 기록과 점유를 조회·저장함
final class SeatHoldDao {
    // 확보 번호 또는 결제 시도 번호로 조회할 때 해제·확정 상태도 함께 확인함
    private static final String HOLD_QUERY = """
            SELECT h.hold_id, h.screening_id, h.seat_key, h.general_count, h.youth_count, h.senior_count,
                   h.preferential_count, h.expires_at, h.released_at IS NOT NULL AS released,
                   b.booking_id IS NOT NULL AS confirmed
            FROM seat_holds h
            LEFT JOIN bookings b ON b.hold_id = h.hold_id
            WHERE h.member_id = ? AND
            """;

    // 회차를 잠근 뒤 좌석의 상영관과 마감 시각을 확인할 때 사용함
    record Screening(long movieId, long auditoriumId, LocalDateTime startsAt) {}

    // 확보할 때 저장한 선택값과 만료·해제·확정 상태를 읽을 때 사용함
    record Hold(
            long holdId, long showtimeId, String seatKey, AudienceCounts audience, LocalDateTime expiresAt,
            boolean released, boolean confirmed
    ) {
        // 회차·인원·좌석 묶음이 처음 확보한 값과 같은지 확인함
        boolean matches(long showtimeId, AudienceCounts audience, String seatKey) {
            return this.showtimeId == showtimeId && this.audience.equals(audience) && this.seatKey.equals(seatKey);
        }
    }

    // 같은 회원의 결제 시도 번호를 한 번에 하나씩 검사하도록 회원 행을 잠금 처리함
    static boolean lockMember(Connection connection, long memberId) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT id FROM members WHERE id = ? FOR UPDATE")) {
            statement.setLong(1, memberId);
            try (var rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    // 같은 회차의 좌석 상태를 한 번에 한 요청만 판단하도록 회차 행을 잠금 처리함
    static Screening lockScreening(Connection connection, long showtimeId) throws SQLException {
        // 회차를 잠근 상태에서 상영관과 시작 시각을 조회함
        String sql = """
                SELECT movie_id, auditorium_id, starts_at
                FROM screenings
                WHERE screening_id = ?
                FOR UPDATE
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, showtimeId);
            try (var rows = statement.executeQuery()) {
                boolean found = rows.next();
                if (!found) {
                    return null;
                }
                return new Screening(rows.getLong("movie_id"), rows.getLong("auditorium_id"),
                        rows.getObject("starts_at", LocalDateTime.class));
            }
        }
    }

    // 상영 중이면 DB의 현재 시각을, 종영했으면 빈 값을 반환함
    static LocalDateTime currentTimeForShowingMovie(Connection connection, long movieId) throws SQLException {
        // 잠금 대기 이후의 DB 시각을 상영 중인 영화에 한해 조회함
        String sql = """
                SELECT CURRENT_TIMESTAMP AS db_now
                FROM movies
                WHERE id = ?
                  AND is_showing = TRUE
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, movieId);
            try (var rows = statement.executeQuery()) {
                return rows.next() ? rows.getObject("db_now", LocalDateTime.class) : null;
            }
        }
    }

    // 서버가 이미 처리한 회원과 결제 시도 번호의 조합을 조회함
    static Hold findPreviousHold(Connection connection, long memberId, UUID attemptId)
            throws SQLException {
        try (var statement = connection.prepareStatement(HOLD_QUERY + "h.attempt_id = ?")) {
            statement.setLong(1, memberId);
            statement.setString(2, attemptId.toString());
            return readHold(statement);
        }
    }

    // 다른 회원의 확보 번호로는 확보 기록을 조회할 수 없게 회원 번호도 함께 사용함
    static Hold findOwnedHold(Connection connection, long memberId, long holdId) throws SQLException {
        try (var statement = connection.prepareStatement(HOLD_QUERY + "h.hold_id = ?")) {
            statement.setLong(1, memberId);
            statement.setLong(2, holdId);
            return readHold(statement);
        }
    }

    // 두 조회에서 공통으로 확보 당시의 인원과 상태를 읽음
    private static Hold readHold(PreparedStatement statement) throws SQLException {
        try (var rows = statement.executeQuery()) {
            boolean found = rows.next();
            if (!found)
                return null;

            var audience = new AudienceCounts(rows.getInt("general_count"), rows.getInt("youth_count"),
                    rows.getInt("senior_count"), rows.getInt("preferential_count"));

            return new Hold(rows.getLong("hold_id"), rows.getLong("screening_id"),
                    rows.getString("seat_key"), audience, rows.getObject("expires_at", LocalDateTime.class),
                    rows.getBoolean("released"), rows.getBoolean("confirmed"));
        }
    }

    // 만료되기 전에 해제 시각을 기록하고 실제로 변경한 행 수를 반환함
    static int markReleased(Connection connection, long holdId) throws SQLException {
        // 잠금을 기다리는 사이 만료된 확보는 해제 시각을 기록하지 않도록 제한함
        String sql = """
                UPDATE seat_holds
                SET released_at = CURRENT_TIMESTAMP
                WHERE hold_id = ?
                  AND expires_at > CURRENT_TIMESTAMP
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, holdId);
            return statement.executeUpdate();
        }
    }

    // 해제할 확보 번호와 회차에 해당하는 임시 점유만 삭제함
    static void deleteHeldClaims(Connection connection, long showtimeId, long holdId) throws SQLException {
        // 같은 좌석을 새로 확보한 회원의 점유와 이미 확정된 좌석을 보호함
        String sql = """
                DELETE FROM seat_claims
                WHERE screening_id = ?
                  AND hold_id = ?
                  AND claim_state = 'HELD'
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, showtimeId);
            statement.setLong(2, holdId);
            statement.executeUpdate();
        }
    }

    // 실패 원인을 유지하면서 되돌리기에서 발생한 오류도 함께 남김
    static void rollbackAfterFailure(Connection connection, Exception failure) {
        try {
            connection.rollback();
        } catch (SQLException rollbackError) {
            failure.addSuppressed(rollbackError);
        }
    }

    // 좌석 순서가 달라도 같은 묶음으로 비교하도록 정렬한 번호를 연결함
    static String seatKey(List<Long> seats) {
        return seats.stream().sorted().map(String::valueOf).collect(Collectors.joining(","));
    }

    // 상영관에 실제로 속하는 좌석만 세어 요청한 좌석 수와 대조함
    static int countSeats(Connection connection, long auditoriumId, List<Long> seats) throws SQLException {
        // 요청 좌석 중 해당 회차의 상영관에 속한 좌석 개수를 조회함
        String sql = """
                SELECT COUNT(*)
                FROM seats
                WHERE auditorium_id = ?
                  AND seat_id IN (%s)
                """.formatted(placeholders(seats));
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, auditoriumId);
            bindSeatIds(statement, 2, seats);
            try (var rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    // 확정됐거나 아직 만료되지 않은 좌석을 찾아 화면에 충돌 위치를 전달함
    static List<Long> findConflicts(Connection connection, long showtimeId, List<Long> seats, LocalDateTime now)
            throws SQLException {
        // 만료된 임시 점유를 제외하고 현재 충돌하는 좌석 번호를 조회함
        String sql = """
                SELECT seat_id
                FROM seat_claims
                WHERE screening_id = ?
                  AND (claim_state = 'CONFIRMED' OR expires_at > ?)
                  AND seat_id IN (%s)
                ORDER BY seat_id
                """.formatted(placeholders(seats));
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, showtimeId);
            statement.setObject(2, now);
            bindSeatIds(statement, 3, seats);
            try (var rows = statement.executeQuery()) {
                List<Long> conflicts = new ArrayList<>();
                while (rows.next()) {
                    conflicts.add(rows.getLong("seat_id"));
                }
                return conflicts;
            }
        }
    }

    // 새로 확보하는 좌석에 남아 있는 만료된 점유만 정리함
    static void deleteExpiredClaims(
            Connection connection, long showtimeId, List<Long> seats, LocalDateTime now
    ) throws SQLException {
        // 같은 회차의 만료된 점유만 삭제해 요청 좌석을 다시 확보할 수 있게 함
        String sql = """
                DELETE FROM seat_claims
                WHERE screening_id = ?
                  AND claim_state = 'HELD'
                  AND expires_at <= ?
                  AND seat_id IN (%s)
                """.formatted(placeholders(seats));
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, showtimeId);
            statement.setObject(2, now);
            bindSeatIds(statement, 3, seats);
            statement.executeUpdate();
        }
    }

    // 새 결제 시도의 회원·회차·인원과 만료 시각을 기록하고 확보 번호를 얻음
    static long insertHold(
            Connection connection, long memberId, SeatHoldRequest request, String seatKey, LocalDateTime expiresAt
    ) throws SQLException {
        // 동일한 시도 번호로 다시 요청할 때 비교할 선택값을 저장함
        String sql = """
                INSERT INTO seat_holds (member_id, attempt_id, screening_id, seat_key, general_count,
                    youth_count, senior_count, preferential_count, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            AudienceCounts audience = request.audience();
            statement.setLong(1, memberId);
            statement.setString(2, request.attemptId().toString());
            statement.setLong(3, request.showtimeId());
            statement.setString(4, seatKey);
            statement.setInt(5, audience.general());
            statement.setInt(6, audience.youth());
            statement.setInt(7, audience.senior());
            statement.setInt(8, audience.preferential());
            statement.setObject(9, expiresAt);
            statement.executeUpdate();
            try (var keys = statement.getGeneratedKeys()) {
                boolean generated = keys.next();
                if (!generated) {
                    throw new SQLException("생성된 좌석 확보 번호를 읽지 못했습니다.");
                }
                return keys.getLong(1);
            }
        }
    }

    // 확보 번호를 좌석별 점유에 연결해 기존 잔여석 조회에 바로 반영함
    static void insertClaims(
            Connection connection, SeatHoldRequest request, long auditoriumId, long holdId, LocalDateTime expiresAt
    ) throws SQLException {
        // 한 요청의 모든 좌석에 같은 확보 번호와 만료 시각을 지정함
        String sql = """
                INSERT INTO seat_claims (screening_id, seat_id, auditorium_id, claim_state, expires_at, hold_id)
                VALUES (?, ?, ?, 'HELD', ?, ?)
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, request.showtimeId());
            statement.setLong(3, auditoriumId);
            statement.setObject(4, expiresAt);
            statement.setLong(5, holdId);
            for (long seatId : request.seatIds()) {
                statement.setLong(2, seatId);
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    // 요청한 좌석 수만큼 SQL 바인딩 자리를 생성함
    static String placeholders(List<Long> seats) {
        return String.join(", ", Collections.nCopies(seats.size(), "?"));
    }

    // 좌석 번호를 문자열 붙이기 없이 각 입력 자리에 설정함
    static void bindSeatIds(PreparedStatement statement, int start, List<Long> seats) throws SQLException {
        for (int index = 0; index < seats.size(); index++) {
            statement.setLong(start + index, seats.get(index));
        }
    }
}
