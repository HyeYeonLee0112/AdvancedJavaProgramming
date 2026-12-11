package cinema.server.booking;

import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.BookingAttemptResult;
import cinema.dto.booking.BookingDetailResult;
import cinema.dto.booking.BookingDetail;
import cinema.dto.booking.BookingDetail.BookedSeat;
import cinema.dto.booking.BookingDetail.BookingStatus;
import cinema.dto.booking.BookingDetail.BookingSummary;
import cinema.dto.booking.BookingErrorCode;
import cinema.dto.booking.CancelBookingResult;
import cinema.dto.booking.CreateBookingRequest;
import cinema.dto.booking.CreateBookingResult;
import cinema.dto.booking.MyBookingsResult;
import cinema.dto.booking.PaymentMethod;
import cinema.dto.booking.PriceQuote;
import cinema.server.db.DbConnection;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;

// 좌석 확보를 예매로 확정하고 본인 예매의 조회와 전체 취소를 처리함
final class BookingDao {
    private static final int MAX_BOOKING_NUMBER_LENGTH = 40;

    // 결제 결과 복구와 예매 상세에서 당시 금액과 관람 정보를 같은 열에서 읽음
    private static final String STORED_BOOKING_SELECT = """
            SELECT b.booking_id, b.booking_no, b.screening_id, b.hold_id, b.general_count,
                   b.youth_count, b.senior_count, b.preferential_count, b.payment_method, b.booked_at,
                   b.status, b.unit_price, b.base_amount, b.discount_amount, b.total_amount, b.discount_rate,
                   m.title, m.rating, m.runtime_minutes, a.name AS auditorium_name, s.starts_at
            FROM bookings b
            JOIN screenings s
              ON s.screening_id = b.screening_id
            JOIN movies m
              ON m.id = s.movie_id
            JOIN auditoriums a
              ON a.auditorium_id = s.auditorium_id
            WHERE b.member_id = ?
            """;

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

    // 예매의 변경에 필요한 저장 번호와 최초 확보 번호, 예매 상세를 보관함
    private record SavedBooking(long bookingId, long holdId, BookingDetail detail) {}

    // 세션에서 확인한 회원 번호로 예매를 처리하고 모든 변경을 함께 저장함
    CreateBookingResult createBooking(long memberId, CreateBookingRequest request) throws SQLException {
        // 재전송 여부를 확인할 수 있도록 결제 요청 번호까지 검증함
        boolean invalidRequest = request == null || !request.isValid() || request.requestId() == null;
        if (invalidRequest) {
            return CreateBookingResult.failure(BookingErrorCode.INVALID_INPUT);
        }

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

    // 세션에서 확인한 회원의 요청만 조회하고 저장된 결과가 아직 없으면 확인 대기 상태를 반환함
    BookingAttemptResult findBookingAttempt(long memberId, UUID requestId) throws SQLException {
        boolean missingRequestId = requestId == null;
        if (missingRequestId) {
            return BookingAttemptResult.failure(BookingErrorCode.INVALID_INPUT);
        }

        try (Connection connection = DbConnection.open()) {
            SavedBooking saved = findSavedBooking(connection, memberId, requestId);
            boolean notConfirmed = saved == null;
            if (notConfirmed) {
                return BookingAttemptResult.notConfirmed();
            }
            return BookingAttemptResult.confirmed(saved.detail());
        }
    }

    // 좌석을 묶기 전에 목록과 상세에서 사용하는 예매의 공통 정보를 읽음
    private record BookingHeader(
            String bookingNumber, long showtimeId, String title, String auditoriumName,
            LocalDateTime startsAt, AudienceCounts audience, LocalDateTime bookedAt, BookingStatus status
    ) {
        // 예매 당시 좌석을 붙여 응답에 사용할 관람 요약을 만듦
        BookingSummary withSeats(List<BookedSeat> seats) {
            return new BookingSummary(bookingNumber, showtimeId, title, auditoriumName, startsAt,
                    audience, seats, bookedAt, status);
        }
    }

    // 세션에서 확인한 회원의 예매를 좌석과 함께 최신순으로 조회함
    MyBookingsResult listMyBookings(long memberId) throws SQLException {
        // 같은 예매의 좌석 행을 연속으로 읽을 수 있도록 예매 순서와 좌석 순서를 지정함
        String sql = """
                SELECT b.booking_id, b.booking_no, b.screening_id, b.general_count, b.youth_count,
                       b.senior_count, b.preferential_count, b.status, b.booked_at,
                       m.title, a.name AS auditorium_name, s.starts_at, bs.seat_id, bs.seat_name
                FROM bookings b
                JOIN screenings s
                  ON s.screening_id = b.screening_id
                JOIN movies m
                  ON m.id = s.movie_id
                JOIN auditoriums a
                  ON a.auditorium_id = s.auditorium_id
                JOIN booking_seats bs
                  ON bs.booking_id = b.booking_id
                JOIN seats seat
                  ON seat.seat_id = bs.seat_id
                WHERE b.member_id = ?
                ORDER BY b.booked_at DESC, b.booking_id DESC, seat.seat_row, seat.seat_number
                """;
        try (Connection connection = DbConnection.open();
             var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, memberId);
            try (var rows = statement.executeQuery()) {
                return MyBookingsResult.success(readBookingHistory(rows));
            }
        }
    }

    // 회원과 예매번호가 모두 일치할 때만 예매 당시 금액과 좌석을 반환함
    BookingDetailResult getMyBooking(long memberId, String bookingNumber) throws SQLException {
        boolean invalidBookingNumber = isInvalidBookingNumber(bookingNumber);
        if (invalidBookingNumber) {
            return BookingDetailResult.failure(BookingErrorCode.INVALID_INPUT);
        }

        try (Connection connection = DbConnection.open()) {
            SavedBooking saved = findBookingByNumber(connection, memberId, bookingNumber);
            boolean notFound = saved == null;
            if (notFound) {
                return BookingDetailResult.failure(BookingErrorCode.BOOKING_NOT_FOUND);
            }
            return BookingDetailResult.success(saved.detail());
        }
    }

    // 본인 예매의 상태 변경과 확정 좌석 해제를 한 트랜잭션으로 처리함
    CancelBookingResult cancelBooking(long memberId, String bookingNumber) throws SQLException {
        boolean invalidBookingNumber = isInvalidBookingNumber(bookingNumber);
        if (invalidBookingNumber) {
            return CancelBookingResult.failure(BookingErrorCode.INVALID_INPUT);
        }

        try (Connection connection = DbConnection.open()) {
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            connection.setAutoCommit(false);
            try {
                CancelBookingResult result = cancelWithinTransaction(connection, memberId, bookingNumber);
                boolean cancelled = result.success();
                if (cancelled) {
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

    // 예매의 소유권을 확인하고 회원·회차를 확보 및 확정과 같은 순서로 잠금
    private static CancelBookingResult cancelWithinTransaction(Connection connection, long memberId, String bookingNumber)
            throws SQLException {
        boolean hasMember = SeatHoldDao.lockMember(connection, memberId);
        if (!hasMember) {
            return CancelBookingResult.failure(BookingErrorCode.SESSION_EXPIRED);
        }

        OptionalLong ownedShowtime = findOwnedShowtimeId(connection, memberId, bookingNumber);
        boolean missingBooking = ownedShowtime.isEmpty();
        if (missingBooking) {
            return CancelBookingResult.failure(BookingErrorCode.BOOKING_NOT_FOUND);
        }

        long showtimeId = ownedShowtime.orElseThrow();
        var screening = SeatHoldDao.lockScreening(connection, showtimeId);
        boolean missingScreening = screening == null;
        if (missingScreening) {
            return CancelBookingResult.failure(BookingErrorCode.SHOWTIME_NOT_FOUND);
        }

        // 잠금이 끝난 뒤 최신 상태와 예매 당시 좌석을 확인함
        SavedBooking saved = findBookingByNumber(connection, memberId, bookingNumber);
        boolean bookingDisappeared = saved == null;
        if (bookingDisappeared) {
            return CancelBookingResult.failure(BookingErrorCode.BOOKING_NOT_FOUND);
        }

        BookingSummary summary = saved.detail().summary();
        boolean alreadyCancelled = summary.status() == BookingStatus.CANCELLED;
        if (alreadyCancelled) {
            // 이전 취소 응답이 끊겨 재요청해도 기존 취소 내역을 반환함
            return CancelBookingResult.success(saved.detail());
        }

        // 활성 예매 한 건과 그 예매에 기록된 모든 좌석이 같이 바뀌는지 확인함
        int bookedSeatCount = summary.seats().size();
        boolean missingBookedSeats = bookedSeatCount == 0;
        if (missingBookedSeats) {
            return CancelBookingResult.failure(BookingErrorCode.SERVER_ERROR);
        }

        int updated = markBookingCancelled(connection, saved.bookingId(), memberId);
        boolean changedOneBooking = updated == 1;
        if (!changedOneBooking) {
            return CancelBookingResult.failure(BookingErrorCode.SERVER_ERROR);
        }

        int removed = deleteConfirmedClaims(connection, saved.bookingId(), showtimeId, saved.holdId());
        boolean allSeatsReleased = removed == bookedSeatCount;
        if (!allSeatsReleased) {
            // 좌석 일부만 해제됐으면 호출자가 예매 상태와 좌석을 함께 되돌림
            return CancelBookingResult.failure(BookingErrorCode.SERVER_ERROR);
        }

        SavedBooking cancelled = findBookingByNumber(connection, memberId, bookingNumber);
        boolean missingCancelledBooking = cancelled == null;
        if (missingCancelledBooking) {
            return CancelBookingResult.failure(BookingErrorCode.SERVER_ERROR);
        }
        return CancelBookingResult.success(cancelled.detail());
    }

    // 상세 조회와 취소에 사용하는 예매번호가 저장 형식에 맞는 기본 길이를 갖는지 검사함
    private static boolean isInvalidBookingNumber(String bookingNumber) {
        return bookingNumber == null || bookingNumber.isBlank()
                || bookingNumber.length() > MAX_BOOKING_NUMBER_LENGTH;
    }

    // 잠글 회차를 찾기 위해 본인 예매의 회차 번호만 먼저 읽음
    private static OptionalLong findOwnedShowtimeId(Connection connection, long memberId, String bookingNumber)
            throws SQLException {
        // 다른 회원의 예매번호를 알아도 그 회차를 조회할 수 없게 함
        String sql = """
                SELECT screening_id
                FROM bookings
                WHERE member_id = ?
                  AND booking_no = ?
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, memberId);
            statement.setString(2, bookingNumber);
            try (var rows = statement.executeQuery()) {
                return rows.next() ? OptionalLong.of(rows.getLong("screening_id")) : OptionalLong.empty();
            }
        }
    }

    // 소유권과 활성 상태를 조건으로 본인 예매 한 건의 상태만 변경함
    private static int markBookingCancelled(Connection connection, long bookingId, long memberId) throws SQLException {
        // 티켓의 좌석과 결제 정보는 취소 후에도 조회할 수 있도록 그대로 보관함
        String sql = """
                UPDATE bookings
                SET status = 'CANCELLED'
                WHERE booking_id = ?
                  AND member_id = ?
                  AND status = 'ACTIVE'
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, bookingId);
            statement.setLong(2, memberId);
            return statement.executeUpdate();
        }
    }

    // 해당 예매의 좌석 중 같은 회차와 확보 번호로 확정한 점유만 해제함
    private static int deleteConfirmedClaims(Connection connection, long bookingId, long showtimeId, long holdId)
            throws SQLException {
        // 예매 당시 좌석 기록은 유지하고 현재 좌석 점유 행만 삭제함
        String sql = """
                DELETE c
                FROM seat_claims c
                JOIN booking_seats bs
                  ON bs.seat_id = c.seat_id
                WHERE bs.booking_id = ?
                  AND c.screening_id = ?
                  AND c.hold_id = ?
                  AND c.claim_state = 'CONFIRMED'
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, bookingId);
            statement.setLong(2, showtimeId);
            statement.setLong(3, holdId);
            return statement.executeUpdate();
        }
    }

    // 정렬된 조회 행에서 같은 예매의 좌석을 모아 한 건의 요약으로 반환함
    private static List<BookingSummary> readBookingHistory(ResultSet rows) throws SQLException {
        List<BookingSummary> bookings = new ArrayList<>();
        boolean hasRow = rows.next();
        while (hasRow) {
            long bookingId = rows.getLong("booking_id");
            BookingHeader header = readBookingHeader(rows);
            List<BookedSeat> seats = new ArrayList<>();
            do {
                seats.add(new BookedSeat(rows.getLong("seat_id"), rows.getString("seat_name")));
                hasRow = rows.next();
            } while (hasRow && rows.getLong("booking_id") == bookingId);
            bookings.add(header.withSeats(seats));
        }
        return bookings;
    }

    // 회원·회차를 확보와 같은 순서로 잠그고 검증·승인·저장을 이어서 처리함
    private CreateBookingResult createWithinTransaction(
            Connection connection, long memberId, CreateBookingRequest request
    ) throws SQLException {
        boolean hasMember = SeatHoldDao.lockMember(connection, memberId);
        if (!hasMember) {
            return CreateBookingResult.failure(BookingErrorCode.SESSION_EXPIRED);
        }

        // 회원 잠금으로 중복 요청을 순서대로 처리하고 만료 검사 전에 최초 성공 결과를 확인함
        SavedBooking saved = findSavedBooking(connection, memberId, request.requestId());
        boolean alreadyConfirmed = saved != null;
        if (alreadyConfirmed) {
            boolean requestChanged = !matchesSavedRequest(saved, request);
            if (requestChanged) {
                return CreateBookingResult.failure(BookingErrorCode.INVALID_INPUT);
            }
            return CreateBookingResult.success(saved.detail());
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
        boolean approved = payments.approve(request.paymentMethod());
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

    // 같은 요청 번호로 다른 내용이 들어오면 새 결제로 처리되지 않도록 저장값과 비교함
    private static boolean matchesSavedRequest(SavedBooking saved, CreateBookingRequest request) {
        BookingDetail detail = saved.detail();
        BookingSummary summary = detail.summary();
        boolean sameHoldAndShowtime = saved.holdId() == request.holdId() && summary.showtimeId() == request.showtimeId();
        boolean sameAudience = summary.audience().equals(request.audience());
        List<Long> bookedSeatIds = summary.seats().stream().map(BookedSeat::seatId).toList();
        boolean sameSeats = SeatHoldDao.seatKey(bookedSeatIds).equals(SeatHoldDao.seatKey(request.seatIds()));
        boolean sameMethod = detail.paymentMethod() == request.paymentMethod();
        boolean sameAmount = detail.priceQuote().totalAmount() == request.expectedTotalAmount();
        return sameHoldAndShowtime && sameAudience && sameSeats && sameMethod && sameAmount;
    }

    // 상영이 끝났어도 회원과 요청 번호가 맞으면 저장 당시의 결제 정보와 좌석을 조회함
    private static SavedBooking findSavedBooking(Connection connection, long memberId, UUID requestId)
            throws SQLException {
        // 결제 복구 요청은 예매번호 대신 처음 결제할 때 보낸 요청 번호로 조회함
        String sql = STORED_BOOKING_SELECT + "  AND b.request_key = ?";
        return findStoredBooking(connection, memberId, requestId.toString(), sql);
    }

    // 상영을 마쳤거나 취소한 본인 예매도 예매번호로 확인할 수 있게 함
    private static SavedBooking findBookingByNumber(Connection connection, long memberId, String bookingNumber)
            throws SQLException {
        // 예매 내역과 취소 확인은 화면에서 쓰는 예매번호로 조회함
        String sql = STORED_BOOKING_SELECT + "  AND b.booking_no = ?";
        return findStoredBooking(connection, memberId, bookingNumber, sql);
    }

    // 회원과 조회에 쓸 번호를 묶어 예매 당시 금액과 좌석을 복원함
    private static SavedBooking findStoredBooking(Connection connection, long memberId, String lookupKey, String sql)
            throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, memberId);
            statement.setString(2, lookupKey);
            try (var rows = statement.executeQuery()) {
                boolean found = rows.next();
                if (!found) {
                    return null;
                }

                List<BookedSeat> seats = findBookedSeats(connection, rows.getLong("booking_id"));
                BookingSummary summary = readBookingHeader(rows).withSeats(seats);
                var price = new PriceQuote(rows.getInt("unit_price"), rows.getInt("base_amount"),
                        rows.getInt("discount_amount"), rows.getInt("total_amount"), rows.getInt("discount_rate"));
                PaymentMethod method = PaymentMethod.valueOf(rows.getString("payment_method"));
                var detail = new BookingDetail(summary, rows.getString("rating"), rows.getInt("runtime_minutes"),
                        method, price);
                return new SavedBooking(rows.getLong("booking_id"), rows.getLong("hold_id"), detail);
            }
        }
    }

    // 조회 결과에서 목록과 상세가 함께 사용하는 관람 정보와 예매 상태를 읽음
    private static BookingHeader readBookingHeader(ResultSet rows) throws SQLException {
        var audience = new AudienceCounts(rows.getInt("general_count"), rows.getInt("youth_count"),
                rows.getInt("senior_count"), rows.getInt("preferential_count"));
        return new BookingHeader(rows.getString("booking_no"), rows.getLong("screening_id"),
                rows.getString("title"), rows.getString("auditorium_name"),
                rows.getObject("starts_at", LocalDateTime.class), audience,
                rows.getObject("booked_at", LocalDateTime.class), BookingStatus.valueOf(rows.getString("status")));
    }

    // 최초 응답과 같은 좌석 배치 순서로 예매 당시 좌석 이름을 읽음
    private static List<BookedSeat> findBookedSeats(Connection connection, long bookingId) throws SQLException {
        // 현재 점유 상태에 상관없이 예매에 연결된 좌석과 저장된 좌석명을 조회함
        String sql = """
                SELECT bs.seat_id, bs.seat_name
                FROM booking_seats bs
                JOIN seats s
                  ON s.seat_id = bs.seat_id
                WHERE bs.booking_id = ?
                ORDER BY s.seat_row, s.seat_number
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, bookingId);
            try (var rows = statement.executeQuery()) {
                List<BookedSeat> seats = new ArrayList<>();
                while (rows.next()) {
                    seats.add(new BookedSeat(rows.getLong("seat_id"), rows.getString("seat_name")));
                }
                return seats;
            }
        }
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

    // 서버가 계산한 금액과 결제 요청 번호를 저장하고 좌석을 연결할 예매 ID를 읽음
    private static long insertBooking(Connection connection, long memberId, CreateBookingRequest request,
                                      String bookingNumber, PriceQuote price, LocalDateTime bookedAt) throws SQLException {
        // 응답이 끊겨도 같은 회원과 요청 번호로 예매를 찾을 수 있도록 함께 기록함
        String sql = """
                INSERT INTO bookings (booking_no, member_id, screening_id, hold_id, general_count, youth_count,
                    senior_count, preferential_count, payment_method, unit_price, base_amount, discount_amount,
                    total_amount, discount_rate, booked_at, request_key)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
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
            statement.setString(16, request.requestId().toString());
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
