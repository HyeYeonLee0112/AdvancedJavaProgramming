package cinema.server.booking;

import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.BookingDetail;
import cinema.dto.booking.BookingDetail.BookedSeat;
import cinema.dto.booking.BookingDetail.BookingStatus;
import cinema.dto.booking.BookingDetail.BookingSummary;
import cinema.dto.booking.BookingErrorCode;
import cinema.dto.booking.CreateBookingRequest;
import cinema.dto.booking.CreateBookingResult;
import cinema.dto.booking.PaymentMethod;
import cinema.dto.booking.PriceQuote;
import cinema.server.db.DbConnection;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// 유효한 좌석 확보를 카드로 모의 승인하고 예매 정보와 좌석을 함께 확정함
final class BookingDao {
    private final QuoteCalculator calculator = new QuoteCalculator();
    private final MockPaymentService payments;

    // 서버 기본 동작에서 모의 카드 승인 서비스를 사용함
    BookingDao() {
        this(new MockPaymentService());
    }

    // 승인과 거절을 검증할 수 있도록 사용할 모의 승인 서비스를 받음
    BookingDao(MockPaymentService payments) {
        this.payments = payments;
    }

    // 예매 응답에 필요한 상영 정보와 같은 조회에서 얻은 DB 시각을 보관함
    private record ShowtimeDetails(
            String title, String rating, int runtimeMinutes, String auditoriumName, LocalDateTime now
    ) {}

    // 세션에서 확인한 회원 번호로 카드 예매를 처리하고 모든 변경을 함께 저장함
    CreateBookingResult createBooking(long memberId, CreateBookingRequest request) throws SQLException {
    	
    	//입력 예외처리
        boolean invalidRequest = request == null || !request.isValid() 
        		|| request.paymentMethod() != PaymentMethod.CARD;
        if (invalidRequest) 
            return CreateBookingResult.failure(BookingErrorCode.INVALID_INPUT);

        try (Connection connection = DbConnection.open()) {
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            connection.setAutoCommit(false);
            try {
                CreateBookingResult result = createWithinTransaction(connection, memberId, request);
                boolean saved = result.success();
                if (saved) {
                    connection.commit();
                } else {
                    connection.rollback();
                }
                return result;
            } catch (SQLException | RuntimeException error) {
                SeatHoldDao.rollbackAfterFailure(connection, error);
                throw error;
            }
        }
    }

    // 회원·회차를 확보와 같은 순서로 잠그고 검증·승인·저장을 이어서 처리함
    private CreateBookingResult createWithinTransaction(
            Connection connection, long memberId, CreateBookingRequest request
    ) throws SQLException {
        boolean hasMember = SeatHoldDao.lockMember(connection, memberId);
        if (!hasMember) {
            return CreateBookingResult.failure(BookingErrorCode.SESSION_EXPIRED);
        }
        SeatHoldDao.Screening screening = SeatHoldDao.lockScreening(connection, request.showtimeId());
        boolean missingScreening = screening == null;
        if (missingScreening) {
            return CreateBookingResult.failure(BookingErrorCode.SHOWTIME_NOT_FOUND);
        }

        ShowtimeDetails showtime = findShowingDetails(connection, request.showtimeId());
        boolean movieEnded = showtime == null;
        if (movieEnded) {
            return CreateBookingResult.failure(BookingErrorCode.SHOWTIME_NOT_FOUND);
        }
        LocalDateTime now = showtime.now();
        boolean closed = !screening.startsAt().isAfter(now);
        if (closed) {
            return CreateBookingResult.failure(BookingErrorCode.SHOWTIME_CLOSED);
        }

        SeatHoldDao.Hold hold = SeatHoldDao.findOwnedHold(connection, memberId, request.holdId());
        boolean unusableHold = hold == null || hold.released() || hold.confirmed();
        if (unusableHold) {
            return CreateBookingResult.failure(BookingErrorCode.HOLD_NOT_FOUND);
        }
        boolean expired = !hold.expiresAt().isAfter(now);
        if (expired) {
            return CreateBookingResult.failure(BookingErrorCode.HOLD_EXPIRED);
        }
        String seatKey = SeatHoldDao.seatKey(request.seatIds());
        boolean changedSelection = !hold.matches(request.showtimeId(), request.audience(), seatKey);
        if (changedSelection) {
            return CreateBookingResult.failure(BookingErrorCode.INVALID_INPUT);
        }

        List<BookedSeat> seats = findHeldSeats(connection, request, screening.auditoriumId(), now);
        List<Long> heldSeatIds = seats.stream().map(BookedSeat::seatId).toList();

        // 요청 좌석 중 본인의 holdId로 확정할 수 없는 좌석을 충돌로 분류함
        // 해당 좌석의 유효한 임시 점유가 없거나 다른 holdId에 속하는 경우를 포함함
        List<Long> conflicts = new ArrayList<>();
        for (long seatId : request.seatIds()) {
            boolean seatNotHeld = !heldSeatIds.contains(seatId);
            if (seatNotHeld) {
                conflicts.add(seatId);
            }
        }

        boolean hasConflicts = !conflicts.isEmpty();
        if (hasConflicts) {
            return CreateBookingResult.seatConflict(conflicts);
        }

        //금액 계산
        PriceQuote price = calculator.calculate(request.audience(), screening.startsAt());
        boolean priceChanged = price.totalAmount() != request.expectedTotalAmount();
        if (priceChanged) {
            return CreateBookingResult.priceChanged(price);
        }
        boolean approved = payments.approveCard();
        if (!approved) {
            return CreateBookingResult.failure(BookingErrorCode.PAYMENT_DECLINED);
        }

        String bookingNumber = "B-" + UUID.randomUUID();
        long bookingId = insertBooking(connection, memberId, request, bookingNumber, price, now);
        insertSeats(connection, bookingId, seats);
        int confirmedCount = confirmSeats(connection, request);
        boolean incomplete = confirmedCount != seats.size();
        if (incomplete) {
            // 저장 중 확보가 만료된 경우 일부만 확정되지 않도록 전체를 되돌림
            return CreateBookingResult.seatConflict(request.seatIds());
        }

        var summary = new BookingSummary(bookingNumber, request.showtimeId(), showtime.title(),
                showtime.auditoriumName(), screening.startsAt(), request.audience(), seats, now, BookingStatus.ACTIVE);
        return CreateBookingResult.success(
                new BookingDetail(summary, showtime.rating(), showtime.runtimeMinutes(), request.paymentMethod(), price));
    }

    // 회차 잠금 대기가 끝난 뒤 상영 상태와 DB 현재 시각을 확인함
    private static ShowtimeDetails findShowingDetails(Connection connection, long showtimeId) throws SQLException {
        String sql = """
                SELECT m.title, m.rating, m.runtime_minutes, a.name AS auditorium_name, CURRENT_TIMESTAMP AS db_now
                FROM screenings s
                JOIN movies m ON m.id = s.movie_id AND m.is_showing = TRUE
                JOIN auditoriums a ON a.auditorium_id = s.auditorium_id
                WHERE s.screening_id = ?
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, showtimeId);
            try (var rows = statement.executeQuery()) {
                boolean found = rows.next();
                if (!found) {
                    return null;
                }
                return new ShowtimeDetails(rows.getString("title"), rows.getString("rating"),
                        rows.getInt("runtime_minutes"), rows.getString("auditorium_name"),
                        rows.getObject("db_now", LocalDateTime.class));
            }
        }
    }

    // 회차·상영관·확보 번호가 맞고 아직 확보 중인 좌석의 표시 이름을 읽음
    private static List<BookedSeat> findHeldSeats(
            Connection connection, CreateBookingRequest request, long auditoriumId, LocalDateTime now
    ) throws SQLException {
        String sql = """
                SELECT s.seat_id, s.seat_row, s.seat_number
                FROM seat_claims c
                JOIN seats s ON s.seat_id = c.seat_id AND s.auditorium_id = c.auditorium_id
                WHERE c.screening_id = ? AND c.auditorium_id = ? AND c.hold_id = ?
                  AND c.claim_state = 'HELD' AND c.expires_at > ? AND c.seat_id IN (%s)
                ORDER BY s.seat_row, s.seat_number
                """.formatted(SeatHoldDao.placeholders(request.seatIds()));
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, request.showtimeId());
            statement.setLong(2, auditoriumId);
            statement.setLong(3, request.holdId());
            statement.setObject(4, now);
            SeatHoldDao.bindSeatIds(statement, 5, request.seatIds());
            try (var rows = statement.executeQuery()) {
                List<BookedSeat> seats = new ArrayList<>();
                while (rows.next()) {
                    String seatName = rows.getString("seat_row") + rows.getInt("seat_number");
                    seats.add(new BookedSeat(rows.getLong("seat_id"), seatName));
                }
                return seats;
            }
        }
    }

    // 서버가 계산한 금액과 승인된 예매를 저장하고 좌석을 연결할 예매 ID를 읽음
    private static long insertBooking(Connection connection, long memberId, CreateBookingRequest request,
                                      String bookingNumber, PriceQuote price, LocalDateTime bookedAt) throws SQLException {
        String sql = """
                INSERT INTO bookings (booking_no, member_id, screening_id, hold_id, general_count, youth_count,
                    senior_count, preferential_count, payment_method, unit_price, base_amount, discount_amount,
                    total_amount, discount_rate, booked_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            AudienceCounts audience = request.audience();
            statement.setString(1, bookingNumber);
            statement.setLong(2, memberId);
            statement.setLong(3, request.showtimeId());
            statement.setLong(4, request.holdId());
            statement.setInt(5, audience.general());
            statement.setInt(6, audience.youth());
            statement.setInt(7, audience.senior());
            statement.setInt(8, audience.preferential());
            statement.setString(9, request.paymentMethod().name());
            statement.setInt(10, price.unitPrice());
            statement.setInt(11, price.baseAmount());
            statement.setInt(12, price.discountAmount());
            statement.setInt(13, price.totalAmount());
            statement.setInt(14, price.discountRate());
            statement.setObject(15, bookedAt);
            statement.executeUpdate();
            try (var keys = statement.getGeneratedKeys()) {
                boolean generated = keys.next();
                if (!generated) {
                    throw new SQLException("생성된 예매 ID를 읽지 못했습니다.");
                }
                return keys.getLong(1);
            }
        }
    }

    // 예매 당시의 좌석 이름을 예매에 연결해 남김
    private static void insertSeats(Connection connection, long bookingId, List<BookedSeat> seats) throws SQLException {
        String sql = "INSERT INTO booking_seats (booking_id, seat_id, seat_name) VALUES (?, ?, ?)";
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, bookingId);
            for (BookedSeat seat : seats) {
                statement.setLong(2, seat.seatId());
                statement.setString(3, seat.seatName());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    // 저장 시점에도 유효한 좌석만 확정 상태로 전환함
    private static int confirmSeats(Connection connection, CreateBookingRequest request) throws SQLException {
        String sql = """
                UPDATE seat_claims SET claim_state = 'CONFIRMED', expires_at = NULL
                WHERE screening_id = ? AND hold_id = ? AND claim_state = 'HELD'
                  AND expires_at > CURRENT_TIMESTAMP AND seat_id IN (%s)
                """.formatted(SeatHoldDao.placeholders(request.seatIds()));
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, request.showtimeId());
            statement.setLong(2, request.holdId());
            SeatHoldDao.bindSeatIds(statement, 3, request.seatIds());
            return statement.executeUpdate();
        }
    }
}
