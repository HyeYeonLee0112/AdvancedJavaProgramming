package cinema.server.booking;

import cinema.dto.booking.BookingErrorCode;
import cinema.dto.booking.ReleaseSeatHoldRequest;
import cinema.dto.booking.SeatHoldErrorCode;
import cinema.dto.booking.SeatHoldRequest;
import cinema.dto.booking.SeatHoldResult;
import cinema.server.auth.AuthService;
import cinema.server.booking.SeatHoldDao.Hold;
import cinema.server.booking.SeatHoldDao.Screening;
import cinema.server.db.DbConnection;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

// 요청 회원과 좌석 상태를 확인하고 확보·해제에 필요한 DB 변경을 하나의 작업으로 관리함
final class SeatHoldService {
    private static final int DEFAULT_HOLD_SECONDS = 300;
    private final AuthService authService;
    private final int holdSeconds;

    // 서버가 사용하는 인증 서비스와 좌석 확보 제한 시간을 설정함
    SeatHoldService(AuthService authService) {
        this.authService = authService;
        this.holdSeconds = configuredHoldSeconds();
    }

    // 선택한 인원·좌석과 로그인 세션을 검증한 뒤 좌석을 확보함
    SeatHoldResult holdSeats(SeatHoldRequest request) {
        boolean invalidRequest = request == null || !request.isValid();
        if (invalidRequest) {
            return SeatHoldResult.failure(SeatHoldErrorCode.INVALID_INPUT);
        }
        OptionalLong member = authService.findSessionMember(request.sessionToken());
        boolean sessionMissing = member.isEmpty();
        if (sessionMissing) {
            return SeatHoldResult.failure(SeatHoldErrorCode.SESSION_EXPIRED);
        }
        try {
            return hold(member.orElseThrow(), request);
        } catch (SQLException | IllegalStateException error) {
            System.err.println("좌석 임시 확보를 저장하지 못했습니다.");
            return SeatHoldResult.failure(SeatHoldErrorCode.SERVER_ERROR);
        }
    }

    // 확보 기록과 좌석 점유를 하나의 트랜잭션으로 저장하고 실패하면 함께 복구함
    private SeatHoldResult hold(long memberId, SeatHoldRequest request) throws SQLException {
        try (Connection connection = DbConnection.open()) {
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            connection.setAutoCommit(false);
            try {
                SeatHoldResult result = holdWithinTransaction(connection, memberId, request);
                boolean held = result.success();
                if (held) {
                    connection.commit();
                } else {
                    connection.rollback();
                }
                return result;
            } catch (SQLException | RuntimeException error) {
                DbConnection.rollbackAfterFailure(connection, error);
                throw error;
            }
        }
    }

    // 회원·회차 순으로 잠근 뒤 충돌이 없는 좌석 묶음만 저장함
    private SeatHoldResult holdWithinTransaction(
            Connection connection, long memberId, SeatHoldRequest request
    ) throws SQLException {
        boolean hasMember = SeatHoldDao.lockMember(connection, memberId);
        if (!hasMember) {
            return SeatHoldResult.failure(SeatHoldErrorCode.SESSION_EXPIRED);
        }

        Screening screening = SeatHoldDao.lockScreening(connection, request.showtimeId());
        boolean missing = screening == null;
        if (missing) {
            return SeatHoldResult.failure(SeatHoldErrorCode.SHOWTIME_NOT_FOUND);
        }
        // 잠금 대기 중 상영이 시작됐을 수 있어 잠금 이후의 DB 시각을 사용함
        LocalDateTime now = SeatHoldDao.currentTimeForShowingMovie(connection, screening.movieId());
        boolean movieEnded = now == null;
        if (movieEnded) {
            return SeatHoldResult.failure(SeatHoldErrorCode.SHOWTIME_NOT_FOUND);
        }
        boolean closed = !screening.startsAt().isAfter(now);
        if (closed) {
            return SeatHoldResult.failure(SeatHoldErrorCode.SHOWTIME_CLOSED);
        }

        // 좌석 순서가 달라도 같은 묶음이 되도록 정렬한 번호를 재시도 비교에 사용함
        String seatKey = SeatHoldDao.seatKey(request.seatIds());
        Hold previous = SeatHoldDao.findPreviousHold(connection, memberId, request.attemptId());
        boolean repeated = previous != null;
        if (repeated) {
            return reuseHold(previous, request, seatKey, now);
        }
        List<Long> seats = request.seatIds();
        boolean seatsInAuditorium = SeatHoldDao.countSeats(connection, screening.auditoriumId(), seats) == seats.size();
        if (!seatsInAuditorium) {
            return SeatHoldResult.failure(SeatHoldErrorCode.INVALID_INPUT);
        }
        List<Long> conflicts = SeatHoldDao.findConflicts(connection, request.showtimeId(), seats, now);
        boolean hasConflicts = !conflicts.isEmpty();
        if (hasConflicts) {
            return SeatHoldResult.conflict(conflicts);
        }

        // 확보 제한 시간이 남아 있어도 상영 시작 시각에는 좌석 확보가 끝나도록 제한함
        LocalDateTime deadline = now.plusSeconds(holdSeconds);
        LocalDateTime expiresAt = deadline.isBefore(screening.startsAt()) ? deadline : screening.startsAt();
        SeatHoldDao.deleteExpiredClaims(connection, request.showtimeId(), seats, now);
        long holdId = SeatHoldDao.insertHold(connection, memberId, request, seatKey, expiresAt);
        SeatHoldDao.insertClaims(connection, request, screening.auditoriumId(), holdId, expiresAt);
        return SeatHoldResult.held(holdId, expiresAt);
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

    // 로그인한 회원의 확보를 해제하고 실패한 경우에만 오류를 반환함
    Optional<BookingErrorCode> releaseSeatHold(ReleaseSeatHoldRequest request) {
        boolean invalidRequest = request == null || request.holdId() <= 0;
        if (invalidRequest) {
            return Optional.of(BookingErrorCode.INVALID_INPUT);
        }
        OptionalLong member = authService.findSessionMember(request.sessionToken());
        boolean sessionMissing = member.isEmpty();
        if (sessionMissing) {
            return Optional.of(BookingErrorCode.SESSION_EXPIRED);
        }
        try {
            return release(member.orElseThrow(), request.holdId());
        } catch (SQLException | IllegalStateException error) {
            System.err.println("좌석 임시 확보를 해제하지 못했습니다.");
            return Optional.of(BookingErrorCode.SERVER_ERROR);
        }
    }

    // 소유한 임시 확보만 해제하고 이미 해제된 요청은 성공으로 처리함
    private Optional<BookingErrorCode> release(long memberId, long holdId) throws SQLException {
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
                DbConnection.rollbackAfterFailure(connection, error);
                throw error;
            }
        }
    }

    // 확정과 같은 순서로 잠근 뒤 해당 확보의 임시 점유만 지우고 해제 시각을 기록함
    private static Optional<BookingErrorCode> releaseWithinTransaction(
            Connection connection, long memberId, long holdId
    ) throws SQLException {
        // 좌석 해제 전에 요청 회원과 확보 상태를 확인함
        boolean hasMember = SeatHoldDao.lockMember(connection, memberId);
        if (!hasMember) {
            return Optional.of(BookingErrorCode.SESSION_EXPIRED);
        }
        // 회원 행을 잠근 상태에서 본인의 확보 기록을 읽고 잠글 회차 번호를 확인함
        Hold hold = SeatHoldDao.findOwnedHold(connection, memberId, holdId);
        boolean missing = hold == null;
        if (missing) {
            return Optional.of(BookingErrorCode.HOLD_NOT_FOUND);
        }
        Screening screening = SeatHoldDao.lockScreening(connection, hold.showtimeId());
        boolean invalidHold = screening == null || hold.confirmed();
        if (invalidHold) {
            return Optional.of(BookingErrorCode.HOLD_NOT_FOUND);
        }
        boolean alreadyReleased = hold.released();
        if (alreadyReleased) {
            // 이미 해제한 요청은 다시 변경하지 않고 성공으로 처리함
            return Optional.empty();
        }

        boolean expired = SeatHoldDao.markReleased(connection, holdId) == 0;
        if (expired) {
            return Optional.of(BookingErrorCode.HOLD_EXPIRED);
        }
        SeatHoldDao.deleteHeldClaims(connection, hold.showtimeId(), holdId);
        return Optional.empty();
    }

    // 환경 변수에서 양수 초 단위 제한을 읽고 설정이 없으면 5분을 사용함
    private static int configuredHoldSeconds() {
        String configured = System.getenv("CINEMA_SEAT_HOLD_SECONDS");
        boolean missing = configured == null || configured.isBlank();
        if (missing) {
            return DEFAULT_HOLD_SECONDS;
        }
        int seconds = Integer.parseInt(configured.strip());
        boolean invalid = seconds <= 0;
        if (invalid) {
            throw new IllegalArgumentException("CINEMA_SEAT_HOLD_SECONDS는 양수여야 합니다.");
        }
        return seconds;
    }
}
