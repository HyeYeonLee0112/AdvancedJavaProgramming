package cinema.server.booking;

import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.BookingDetail.BookingStatus;
import cinema.dto.booking.CreateBookingRequest;
import cinema.dto.booking.PaymentMethod;
import cinema.dto.booking.PriceQuote;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;

// 서비스가 전달한 연결로 예매·좌석 정보를 조회하고 예매 확정과 취소에 필요한 SQL을 실행함
final class BookingDao {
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

    // 예매 응답에 필요한 상영 정보와 같은 조회에서 얻은 DB 시각을 보관함
    record ShowtimeDetails(
            String title, String rating, int runtimeMinutes, String auditoriumName, LocalDateTime now
    ) {}

    // 확보한 좌석과 예매 당시 저장한 좌석의 번호와 이름을 담음
    record SeatRow(long seatId, String seatName) {}

    // 목록과 상세 쿼리에서 공통으로 읽는 관람 정보와 예매 상태를 보관함
    record BookingHeader(
            String bookingNumber, long showtimeId, String title, String auditoriumName,
            LocalDateTime startsAt, AudienceCounts audience, LocalDateTime bookedAt, BookingStatus status
    ) {}

    // 한 예매에 속한 좌석을 상영관 배치 순서대로 묶어 전달함
    record BookingRow(BookingHeader header, List<SeatRow> seats) {}

    // 예매 변경에 필요한 내부 번호와 예매 당시 저장된 결제 금액을 함께 전달함
    record SavedBooking(
            long bookingId, long holdId, BookingRow booking, String rating, int runtimeMinutes,
            PaymentMethod paymentMethod, PriceQuote price
    ) {}

    // 세션에서 확인한 회원의 예매를 좌석과 함께 최신순으로 조회함
    static List<BookingRow> listMyBookings(Connection connection, long memberId) throws SQLException {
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
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, memberId);
            try (var rows = statement.executeQuery()) {
                return readBookingHistory(rows);
            }
        }
    }

    // 잠글 회차를 찾기 위해 본인 예매의 회차 번호만 먼저 읽음
    static OptionalLong findOwnedShowtimeId(Connection connection, long memberId, String bookingNumber)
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
    static int markBookingCancelled(Connection connection, long bookingId, long memberId) throws SQLException {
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
    static int deleteConfirmedClaims(Connection connection, long bookingId, long showtimeId, long holdId)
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

    // 정렬된 조회 행에서 같은 예매의 좌석을 모아 예매별로 반환함
    private static List<BookingRow> readBookingHistory(ResultSet rows) throws SQLException {
        List<BookingRow> bookings = new ArrayList<>();
        boolean hasRow = rows.next();
        while (hasRow) {
            long bookingId = rows.getLong("booking_id");
            BookingHeader header = readBookingHeader(rows);
            List<SeatRow> seats = new ArrayList<>();
            do {
                seats.add(new SeatRow(rows.getLong("seat_id"), rows.getString("seat_name")));
                hasRow = rows.next();
            } while (hasRow && rows.getLong("booking_id") == bookingId);
            bookings.add(new BookingRow(header, seats));
        }
        return bookings;
    }

    // 상영이 끝났어도 회원과 요청 번호가 맞으면 저장 당시의 결제 정보와 좌석을 조회함
    static SavedBooking findSavedBooking(Connection connection, long memberId, UUID requestId)
            throws SQLException {
        // 결제 복구 요청은 예매번호 대신 처음 결제할 때 보낸 요청 번호로 조회함
        String sql = STORED_BOOKING_SELECT + "  AND b.request_key = ?";
        return findStoredBooking(connection, memberId, requestId.toString(), sql);
    }

    // 상영을 마쳤거나 취소한 본인 예매도 예매번호로 확인할 수 있게 함
    static SavedBooking findBookingByNumber(Connection connection, long memberId, String bookingNumber)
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

                List<SeatRow> seats = findBookedSeats(connection, rows.getLong("booking_id"));
                var booking = new BookingRow(readBookingHeader(rows), seats);
                var price = new PriceQuote(rows.getInt("unit_price"), rows.getInt("base_amount"),
                        rows.getInt("discount_amount"), rows.getInt("total_amount"), rows.getInt("discount_rate"));
                PaymentMethod method = PaymentMethod.valueOf(rows.getString("payment_method"));
                return new SavedBooking(rows.getLong("booking_id"), rows.getLong("hold_id"), booking,
                        rows.getString("rating"), rows.getInt("runtime_minutes"), method, price);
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
    private static List<SeatRow> findBookedSeats(Connection connection, long bookingId) throws SQLException {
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
                List<SeatRow> seats = new ArrayList<>();
                while (rows.next()) {
                    seats.add(new SeatRow(rows.getLong("seat_id"), rows.getString("seat_name")));
                }
                return seats;
            }
        }
    }

    // 회차 잠금 대기가 끝난 뒤 상영 상태와 DB 현재 시각을 확인함
    static ShowtimeDetails findShowingDetails(Connection connection, long showtimeId) throws SQLException {
        // 기존 내역 조회와 달리 신규 예매는 좌석 확보 이후 편성에서 제외됐거나 판매가 끝난 회차를 거절함
        String sql = """
                SELECT m.title, m.rating, m.runtime_minutes, a.name AS auditorium_name, CURRENT_TIMESTAMP AS db_now
                FROM screenings s
                JOIN movies m ON m.id = s.movie_id
                  AND s.removed_at IS NULL
                  AND m.is_showing = TRUE
                  AND m.release_date <= CURRENT_DATE
                  AND (m.end_date IS NULL OR m.end_date >= CURRENT_DATE)
                  AND DATE(s.starts_at) >= m.release_date
                  AND (m.end_date IS NULL OR DATE(s.starts_at) <= m.end_date)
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
    static List<SeatRow> findHeldSeats(
            Connection connection, CreateBookingRequest request, long auditoriumId, LocalDateTime now
    ) throws SQLException {
        // 요청 좌석 중 지정된 확보 번호로 아직 점유 중인 좌석만 조회함
        String sql = """
                SELECT s.seat_id, s.seat_row, s.seat_number
                FROM seat_claims c
                JOIN seats s ON s.seat_id = c.seat_id AND s.auditorium_id = c.auditorium_id
                WHERE c.screening_id = ?
                  AND c.auditorium_id = ?
                  AND c.hold_id = ?
                  AND c.claim_state = 'HELD'
                  AND c.expires_at > ?
                  AND c.seat_id IN (%s)
                ORDER BY s.seat_row, s.seat_number
                """.formatted(SeatSql.placeholders(request.seatIds()));
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, request.showtimeId());
            statement.setLong(2, auditoriumId);
            statement.setLong(3, request.holdId());
            statement.setObject(4, now);
            SeatSql.bindSeatIds(statement, 5, request.seatIds());
            try (var rows = statement.executeQuery()) {
                List<SeatRow> seats = new ArrayList<>();
                while (rows.next()) {
                    String seatName = rows.getString("seat_row") + rows.getInt("seat_number");
                    seats.add(new SeatRow(rows.getLong("seat_id"), seatName));
                }
                return seats;
            }
        }
    }

    // 서버가 계산한 금액과 결제 요청 번호를 저장하고 좌석을 연결할 예매 ID를 읽음
    static long insertBooking(Connection connection, long memberId, CreateBookingRequest request,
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

    // 예매 당시의 좌석 이름을 예매에 연결해 저장함
    static void insertSeats(Connection connection, long bookingId, List<SeatRow> seats) throws SQLException {
        // 좌석 배치가 달라져도 티켓에 예매 당시 이름을 표시하도록 기록함
        String sql = """
                INSERT INTO booking_seats (booking_id, seat_id, seat_name)
                VALUES (?, ?, ?)
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, bookingId);
            for (SeatRow seat : seats) {
                statement.setLong(2, seat.seatId());
                statement.setString(3, seat.seatName());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    // 저장 시점에도 유효한 좌석만 확정 상태로 전환함
    static int confirmSeats(Connection connection, CreateBookingRequest request) throws SQLException {
        // 저장 직전 확보가 만료된 좌석은 변경 대상에서 제외함
        String sql = """
                UPDATE seat_claims
                SET claim_state = 'CONFIRMED', expires_at = NULL
                WHERE screening_id = ?
                  AND hold_id = ?
                  AND claim_state = 'HELD'
                  AND expires_at > CURRENT_TIMESTAMP
                  AND seat_id IN (%s)
                """.formatted(SeatSql.placeholders(request.seatIds()));
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, request.showtimeId());
            statement.setLong(2, request.holdId());
            SeatSql.bindSeatIds(statement, 3, request.seatIds());
            return statement.executeUpdate();
        }
    }
}
