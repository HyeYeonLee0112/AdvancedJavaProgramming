package cinema.server.booking;

import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.BookingErrorCode;
import cinema.dto.booking.SeatHoldErrorCode;
import cinema.dto.booking.SeatHoldRequest;
import cinema.dto.booking.SeatHoldResult;
import cinema.server.db.DbConnection;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

// 좌석을 묶어서 임시 확보하거나 해제하고 예매 확정에 필요한 확보 기록을 조회함
final class SeatHoldDao {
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

    // 확보 기록과 좌석 점유를 함께 저장하고 실패하면 함께 되돌림
    SeatHoldResult hold(long memberId, SeatHoldRequest request, int holdSeconds) throws SQLException {
        try (Connection connection = DbConnection.open()) {
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            connection.setAutoCommit(false);
            try {
                SeatHoldResult result = holdWithinTransaction(connection, memberId, request, holdSeconds);
                boolean held = result.success();
                if (held) {
                    connection.commit();
                } else {
                    connection.rollback();
                }
                return result;
            } catch (SQLException | RuntimeException error) {
                rollbackAfterFailure(connection, error);
                throw error;
            }
        }
    }

    // 회원·회차 순으로 잠근 뒤 충돌이 없는 좌석 묶음만 저장함
    private SeatHoldResult holdWithinTransaction(
            Connection connection, long memberId, SeatHoldRequest request, int holdSeconds
    ) throws SQLException {
        boolean hasMember = lockMember(connection, memberId);
        if (!hasMember) {
            return SeatHoldResult.failure(SeatHoldErrorCode.SESSION_EXPIRED);
        }

        Screening screening = lockScreening(connection, request.showtimeId());
        boolean missing = screening == null;
        if (missing) {
            return SeatHoldResult.failure(SeatHoldErrorCode.SHOWTIME_NOT_FOUND);
        }
        // 잠금 대기가 끝난 시점에 DB에서 현재 시각을 읽음
        LocalDateTime now = currentTimeForShowingMovie(connection, screening.movieId());
        boolean movieEnded = now == null;
        if (movieEnded) {
            return SeatHoldResult.failure(SeatHoldErrorCode.SHOWTIME_NOT_FOUND);
        }
        boolean closed = !screening.startsAt().isAfter(now);
        if (closed) {
            return SeatHoldResult.failure(SeatHoldErrorCode.SHOWTIME_CLOSED);
        }

        // 좌석 순서가 달라도 같은 묶음이 되도록 정렬한 번호를 재시도 비교에 사용함
        String seatKey = seatKey(request.seatIds());
        Hold previous = findPreviousHold(connection, memberId, request);
        boolean repeated = previous != null;
        if (repeated) {
            return reuseHold(previous, request, seatKey, now);
        }
        List<Long> seats = request.seatIds();
        boolean seatsInAuditorium = countSeats(connection, screening.auditoriumId(), seats) == seats.size();
        if (!seatsInAuditorium) {
            return SeatHoldResult.failure(SeatHoldErrorCode.INVALID_INPUT);
        }
        List<Long> conflicts = findConflicts(connection, request.showtimeId(), seats, now);
        boolean hasConflicts = !conflicts.isEmpty();
        if (hasConflicts) {
            return SeatHoldResult.conflict(conflicts);
        }

        LocalDateTime deadline = now.plusSeconds(holdSeconds);
        LocalDateTime expiresAt = deadline.isBefore(screening.startsAt()) ? deadline : screening.startsAt();
        deleteExpiredClaims(connection, request.showtimeId(), seats, now);
        long holdId = insertHold(connection, memberId, request, seatKey, expiresAt);
        insertClaims(connection, request, screening.auditoriumId(), holdId, expiresAt);
        return SeatHoldResult.held(holdId, expiresAt);
    }

    // 같은 회원의 결제 시도 번호 재사용을 한 번에 하나씩 검사하도록 회원 행을 잠금
    static boolean lockMember(Connection connection, long memberId) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT id FROM members WHERE id = ? FOR UPDATE")) {
            statement.setLong(1, memberId);
            try (var rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    // 같은 회차의 확보 요청이 좌석을 동시에 판정하지 않도록 회차 행을 잠금
    static Screening lockScreening(Connection connection, long showtimeId) throws SQLException {
        String sql = "SELECT movie_id, auditorium_id, starts_at "
        		+ "FROM screenings "
        		+ "WHERE screening_id = ? "
        		+ "FOR UPDATE";  //검색 과정에서 해당 행과 연결된 인덱스 항목이 잠깁
        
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
    private static LocalDateTime currentTimeForShowingMovie(Connection connection, long movieId) throws SQLException {
        String sql = "SELECT CURRENT_TIMESTAMP AS db_now FROM movies WHERE id = ? AND is_showing = TRUE";
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, movieId);
            try (var rows = statement.executeQuery()) {
                return rows.next() ? rows.getObject("db_now", LocalDateTime.class) : null;
            }
        }
    }

    // 서버가 이미 처리한 회원과 결제 시도 번호의 조합을 조회함
    private static Hold findPreviousHold(Connection connection, long memberId, SeatHoldRequest request)
            throws SQLException {
        try (var statement = connection.prepareStatement(HOLD_QUERY + "h.attempt_id = ?")) {
            statement.setLong(1, memberId);
            statement.setString(2, request.attemptId().toString());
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

    // 동일한 선택의 확보가 아직 유효할 때만 최초 확보 결과를 사용함
    private static SeatHoldResult reuseHold(
            Hold previous, SeatHoldRequest request, String seatKey, LocalDateTime now
    ) {
        boolean requestChanged = !previous.matches(request.showtimeId(), request.audience(), seatKey);
        if (requestChanged) {
            return SeatHoldResult.failure(SeatHoldErrorCode.INVALID_INPUT);
        }
        boolean closedHold = previous.released() || previous.confirmed();
        boolean unavailable = closedHold || !previous.expiresAt().isAfter(now);
        if (unavailable) {
            return SeatHoldResult.failure(SeatHoldErrorCode.HOLD_EXPIRED);
        }
        return SeatHoldResult.held(previous.holdId(), previous.expiresAt());
    }

    // 소유한 임시 확보만 해제하고 이미 해제된 요청은 성공으로 처리함
    Optional<BookingErrorCode> release(long memberId, long holdId) throws SQLException {
        try (Connection connection = DbConnection.open()) {
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            connection.setAutoCommit(false);
            try {
                Optional<BookingErrorCode> error = releaseWithinTransaction(connection, memberId, holdId);
                boolean released = error.isEmpty();
                if (released) {
                    connection.commit();
                } else {
                    connection.rollback();
                }
                return error;
            } catch (SQLException | RuntimeException error) {
                rollbackAfterFailure(connection, error);
                throw error;
            }
        }
    }

    // 확정과 같은 순서로 잠근 뒤 해당 확보의 임시 점유만 지우고 해제 시각을 기록함
    private static Optional<BookingErrorCode> releaseWithinTransaction(
            Connection connection, long memberId, long holdId
    ) throws SQLException {
        // 좌석 해제 전에 요청 회원과 확보 상태를 확인함
        boolean hasMember = lockMember(connection, memberId);
        if (!hasMember) {
            return Optional.of(BookingErrorCode.SESSION_EXPIRED);
        }
        // 회원 행을 잠근 상태에서 소유한 확보를 읽어 잠글 회차 번호를 얻음
        Hold hold = findOwnedHold(connection, memberId, holdId);
        boolean missing = hold == null;
        if (missing) {
            return Optional.of(BookingErrorCode.HOLD_NOT_FOUND);
        }
        Screening screening = lockScreening(connection, hold.showtimeId());
        boolean invalidHold = screening == null || hold.confirmed();
        if (invalidHold) {
            return Optional.of(BookingErrorCode.HOLD_NOT_FOUND);
        }
        boolean alreadyReleased = hold.released();
        if (alreadyReleased) {
            // 이미 해제한 요청은 다시 변경하지 않고 성공으로 처리함
            return Optional.empty();
        }

        String markReleased = """
                UPDATE seat_holds SET released_at = CURRENT_TIMESTAMP
                WHERE hold_id = ? AND expires_at > CURRENT_TIMESTAMP
                """;
        try (var statement = connection.prepareStatement(markReleased)) {
            statement.setLong(1, holdId);
            boolean expired = statement.executeUpdate() == 0;
            if (expired) {
                return Optional.of(BookingErrorCode.HOLD_EXPIRED);
            }
        }

        // 좌석이 다시 확보됐더라도 다른 확보 번호의 점유는 지우지 않음
        String deleteClaims = """
                DELETE FROM seat_claims 
                WHERE screening_id = ? AND hold_id = ? AND claim_state = 'HELD'
                """;
        try (var statement = connection.prepareStatement(deleteClaims)) {
            statement.setLong(1, hold.showtimeId());
            statement.setLong(2, holdId);
            statement.executeUpdate();
        }
        return Optional.empty();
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
    private static int countSeats(Connection connection, long auditoriumId, List<Long> seats) throws SQLException {
        String sql = "SELECT COUNT(*) FROM seats WHERE auditorium_id = ? AND seat_id IN (" + placeholders(seats) + ")";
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
    private static List<Long> findConflicts(Connection connection, long showtimeId, List<Long> seats, LocalDateTime now)
            throws SQLException {
        String sql = """
                SELECT seat_id FROM seat_claims
                WHERE screening_id = ? AND (claim_state = 'CONFIRMED' OR expires_at > ?)
                AND seat_id IN (%s) ORDER BY seat_id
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

    // 새로 확보하는 좌석에 남아 있는 만료된 점유만 지움
    private static void deleteExpiredClaims(
            Connection connection, long showtimeId, List<Long> seats, LocalDateTime now
    ) throws SQLException {
        String sql = """
                DELETE FROM seat_claims
                WHERE screening_id = ? AND claim_state = 'HELD' AND expires_at <= ? AND seat_id IN (%s)
                """.formatted(placeholders(seats));
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, showtimeId);
            statement.setObject(2, now);
            bindSeatIds(statement, 3, seats);
            statement.executeUpdate();
        }
    }

    // 새 결제 시도의 회원·회차·인원과 만료 시각을 기록하고 확보 번호를 얻음
    private static long insertHold(
            Connection connection, long memberId, SeatHoldRequest request, String seatKey, LocalDateTime expiresAt
    ) throws SQLException {
        String sql = """
                INSERT INTO seat_holds (member_id, attempt_id, screening_id, seat_key, general_count,
                    youth_count, senior_count, preferential_count, expires_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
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
    private static void insertClaims(
            Connection connection, SeatHoldRequest request, long auditoriumId, long holdId, LocalDateTime expiresAt
    ) throws SQLException {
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

    // 요청한 좌석 수만큼 SQL 바인딩 자리를 만듦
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
