package cinema.server.booking;

import cinema.client.transport.AuthClient;
import cinema.client.transport.BookingClient;
import cinema.client.transport.SocketAuthClient;
import cinema.client.transport.SocketBookingClient;
import cinema.dto.auth.LoginRequest;
import cinema.dto.auth.LoginResult;
import cinema.dto.auth.SignUpRequest;
import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.BookingAttemptResult;
import cinema.dto.booking.BookingDetail;
import cinema.dto.booking.BookingErrorCode;
import cinema.dto.booking.CreateBookingRequest;
import cinema.dto.booking.PaymentMethod;
import cinema.dto.booking.PriceQuote;
import cinema.dto.booking.QuoteRequest;
import cinema.dto.booking.ReleaseSeatHoldRequest;
import cinema.dto.booking.SeatHoldErrorCode;
import cinema.dto.booking.SeatHoldRequest;
import cinema.dto.booking.SeatHoldResult;
import cinema.protocol.BookingProtocol;
import cinema.server.ServerMain;
import cinema.server.db.DbConnection;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

// S7의 요청과 MySQL 저장 결과를 검사하고 실패하면 해당 단계를 출력함
// cinema_s7_test 스키마에 members.sql → movies.sql → showtimes.sql → seat_holds.sql → bookings.sql을 적용함
// Eclipse 실행 설정에 CINEMA_DB_URL, CINEMA_DB_USER, CINEMA_DB_PASSWORD를 지정하고 5100 포트를 비워 둠
// DB 계정에 테스트 스키마의 읽기·쓰기 및 TRIGGER 권한이 있어야 함
// 이 검사가 서버를 별도로 실행하며 테스트 회원과 상영관·회차는 확인용으로 테스트 DB에 남김
public final class BookingSocketCheck {
    private static final String TEST_SCHEMA = "cinema_s7_test";
    private static final InetSocketAddress SERVER = new InetSocketAddress("127.0.0.1", 5100);
    private static final AudienceCounts AUDIENCE = new AudienceCounts(1, 1, 0, 0);
    private static final String TEST_PASSWORD = "s7-test-password";
    private static final AuthClient AUTH = new SocketAuthClient();
    private static final BookingClient CLIENT = new SocketBookingClient();

    // 매 실행마다 만든 테스트 회원과 상영관, 좌석 번호를 묶음
    private record Fixture(long movieId, long auditoriumId, long a1, long a2, long a3,
                           LoginResult first, LoginResult second) {}

    // 테스트용 DB와 포트를 확인하고 임시 서버에서 검사를 실행함
    public static void main(String[] args) throws Exception {
        requireTestSchema();
        requireFreePort();
        Process server = startServer();
        try {
            waitForServer(server);
            Fixture fixture = createFixture();
            checkPaymentMethods(fixture);
            checkConcurrentHolds(fixture);
            checkDeclineAndRetry(fixture);
            checkReassignedSeats(fixture, true);
            checkReassignedSeats(fixture, false);
            checkRollback(fixture);
            checkLostResponse(fixture);
            System.out.println("PASS S7 소켓·MySQL 통합 검증");
        } finally {
            server.destroy();
            boolean stopped = server.waitFor(5, TimeUnit.SECONDS);
            if (!stopped) {
                server.destroyForcibly();
                server.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    // 결제수단 네 가지와 심야 경계의 견적·확정 응답·저장값을 대조함
    private static void checkPaymentMethods(Fixture fixture) throws SQLException {
        String[] times = {"21:59:00", "22:00:00", "05:59:00", "06:00:00"};
        int[] totals = {24_000, 21_600, 21_600, 24_000};
        PaymentMethod[] methods = PaymentMethod.values();
        for (int index = 0; index < methods.length; index++) {
            long showtime = addShowtime(fixture, times[index]);
            PaymentMethod method = methods[index];
            int total = totals[index];
            int discount = 24_000 - total;
            var expected = new PriceQuote(12_000, 24_000, discount, total, discount == 0 ? 0 : 10);
            var quote = CLIENT.getQuote(new QuoteRequest(showtime, AUDIENCE));
            check(quote.success() && expected.equals(quote.quote()), "회차 요금 경계 " + times[index]);

            List<Long> seats = List.of(fixture.a1(), fixture.a2());
            SeatHoldResult held = hold(fixture.first(), showtime, seats);
            var request = booking(fixture.first(), showtime, held.holdId(), seats, method, total, UUID.randomUUID());
            var result = CLIENT.createBooking(request);
            check(result.success(), "모의 승인 " + method);
            BookingDetail detail = result.booking();
            check(detail.paymentMethod() == method && expected.equals(detail.priceQuote()), "결제수단과 확정 금액 " + method);
            List<Long> bookedSeats = detail.summary().seats().stream().map(BookingDetail.BookedSeat::seatId).toList();
            check(bookedSeats.equals(seats), "요청한 좌석 두 개가 응답에 포함됨");
            check(bookingCount(request) == 1, "결제 요청당 예매 한 건");
            verifyStoredBooking(request, detail);
            check(claimCount(held.holdId(), "CONFIRMED") == 2, "요청한 좌석 두 개가 확정됨");
        }
        System.out.println("PASS 결제수단 4종과 심야 할인 경계");
    }

    // A1을 공통으로 포함한 두 요청을 동시에 보내 전체 좌석 단위로 경쟁을 확인함
    private static void checkConcurrentHolds(Fixture fixture) throws Exception {
        long showtime = addShowtime(fixture, "10:00:00");
        var start = new CountDownLatch(1);
        try (var clients = Executors.newFixedThreadPool(2)) {
            var first = clients.submit(() -> {
                start.await();
                return CLIENT.holdSeats(holdRequest(fixture.first(), showtime, List.of(fixture.a1(), fixture.a2())));
            });
            var second = clients.submit(() -> {
                start.await();
                return CLIENT.holdSeats(holdRequest(fixture.second(), showtime, List.of(fixture.a1(), fixture.a3())));
            });
            start.countDown();
            SeatHoldResult a = first.get(8, TimeUnit.SECONDS);
            SeatHoldResult b = second.get(8, TimeUnit.SECONDS);
            check(a.success() != b.success(), "동시에 요청한 두 회원 중 한 명만 성공");
            SeatHoldResult loser = a.success() ? b : a;
            check(loser.errorCode() == SeatHoldErrorCode.SEAT_CONFLICT
                    && loser.conflictSeatIds().equals(List.of(fixture.a1())), "공통 좌석 A1이 충돌로 반환됨");

            // 실패한 회원만 선택한 좌석에 점유 행이 남지 않았는지 확인함
            String sql = "SELECT COUNT(*) FROM seat_claims WHERE screening_id = ? AND seat_id = ?";
            long loserOnlySeat = a.success() ? fixture.a3() : fixture.a2();
            check(readValue(sql, Long.class, showtime, loserOnlySeat) == 0, "실패한 요청의 일부 좌석이 잡히지 않음");
        }
        System.out.println("PASS 두 회원의 동시 좌석 확보");
    }

    // 거절을 재현하는 결제 서비스로 초기 실패를 만들고 소켓으로 같은 확보를 다시 사용함
    private static void checkDeclineAndRetry(Fixture fixture) throws SQLException {
        long showtime = addShowtime(fixture, "11:00:00");
        List<Long> seats = List.of(fixture.a1(), fixture.a2());
        SeatHoldResult held = hold(fixture.first(), showtime, seats);
        var first = booking(fixture.first(), showtime, held.holdId(), seats, PaymentMethod.CARD, 24_000, UUID.randomUUID());
        var decliningDao = new BookingDao(new MockPaymentService(false));
        var declined = decliningDao.createBooking(fixture.first().memberId(), first);
        check(declined.errorCode() == BookingErrorCode.PAYMENT_DECLINED, "모의 승인 거절 응답");
        check(bookingCount(first) == 0 && claimCount(held.holdId(), "HELD") == 2, "거절 뒤 예매 없음과 임시 점유 유지");

        // 최초 확보 만료 시각이 승인 거절 뒤에도 유지됐는지 확인함
        String expiresSql = "SELECT expires_at FROM seat_holds WHERE hold_id = ?";
        LocalDateTime expiresAt = readValue(expiresSql, LocalDateTime.class, held.holdId());
        check(held.expiresAt().equals(expiresAt), "원래 확보 만료 시각 유지");
        var retry = booking(fixture.first(), showtime, held.holdId(), seats, PaymentMethod.CARD, 24_000, UUID.randomUUID());
        check(CLIENT.createBooking(retry).success(), "새 요청 번호로 같은 확보 재시도");
        System.out.println("PASS 승인 거절과 재시도");
    }

    // 먼저 잡았던 회원의 확정·해제 요청이 뒤에 잡은 회원의 좌석을 바꾸지 않는지 검사함
    private static void checkReassignedSeats(Fixture fixture, boolean releaseFirst) throws SQLException {
        long showtime = addShowtime(fixture, releaseFirst ? "12:00:00" : "13:00:00");
        List<Long> seats = List.of(fixture.a1(), fixture.a2());
        SeatHoldResult oldHold = hold(fixture.first(), showtime, seats);
        var release = new ReleaseSeatHoldRequest(fixture.first().sessionToken(), oldHold.holdId());
        if (releaseFirst) {
            check(CLIENT.releaseSeatHold(release).isEmpty(), "최초 확보 해제 성공");
        } else {
            // 테스트 행만 과거 시각으로 옮겨 실제 만료를 기다리지 않고 재현함
            String expireClaims = """
                    UPDATE seat_claims
                    SET expires_at = CURRENT_TIMESTAMP - INTERVAL 1 SECOND
                    WHERE hold_id = ?
                    """;
            executeUpdate(expireClaims, oldHold.holdId());
            expireHold(oldHold.holdId());
        }
        SeatHoldResult newHold = hold(fixture.second(), showtime, seats);
        var late = booking(fixture.first(), showtime, oldHold.holdId(), seats, PaymentMethod.CARD, 24_000, UUID.randomUUID());
        BookingErrorCode expected = releaseFirst ? BookingErrorCode.HOLD_NOT_FOUND : BookingErrorCode.HOLD_EXPIRED;
        check(CLIENT.createBooking(late).errorCode() == expected, "이전 확보로 들어온 늦은 확정 거절");

        var releaseError = CLIENT.releaseSeatHold(release);
        boolean handled = releaseFirst ? releaseError.isEmpty()
                : releaseError.orElse(null) == BookingErrorCode.HOLD_EXPIRED;
        check(handled, "이미 해제되거나 만료된 확보의 늦은 해제 처리");
        check(claimCount(newHold.holdId(), "HELD") == 2, "새 회원의 임시 점유 두 건 보존");
        System.out.println(releaseFirst ? "PASS 해제 뒤 재확보" : "PASS 만료 뒤 재확보");
    }

    // 두 번째 좌석 저장을 실패시켜 예매와 앞서 저장한 좌석이 함께 되돌아가는지 검사함
    private static void checkRollback(Fixture fixture) throws SQLException {
        long showtime = addShowtime(fixture, "14:00:00");
        List<Long> seats = List.of(fixture.a1(), fixture.a2());
        SeatHoldResult held = hold(fixture.first(), showtime, seats);
        var request = booking(fixture.first(), showtime, held.holdId(), seats, PaymentMethod.CARD, 24_000, UUID.randomUUID());
        String trigger = "s7_fail_seat_" + fixture.a2();

        // 실패 전후 좌석 저장 행 수를 비교해 부분 저장이 없는지 확인함
        String countSavedSeats = "SELECT COUNT(*) FROM booking_seats WHERE seat_id IN (?, ?)";
        long savedBefore = readValue(countSavedSeats, Long.class, fixture.a1(), fixture.a2());

        // 이번 실행에서 만든 두 번째 좌석을 저장할 때만 테스트용 SQL 오류를 발생시킴
        String createTrigger = """
                CREATE TRIGGER %s BEFORE INSERT ON booking_seats
                FOR EACH ROW
                BEGIN
                    IF NEW.seat_id = %d THEN
                        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S7 test seat insert failure';
                    END IF;
                END
                """.formatted(trigger, fixture.a2());
        executeUpdate(createTrigger);
        try {
            var failure = CLIENT.createBooking(request);
            check(failure.errorCode() == BookingErrorCode.SERVER_ERROR, "좌석 저장 오류가 응답에 표시됨");
            // 요청 번호의 저장 여부와 관계없이 이 확보로 만들어진 예매 본문을 확인함
            String countBookings = "SELECT COUNT(*) FROM bookings WHERE hold_id = ?";
            check(readValue(countBookings, Long.class, held.holdId()) == 0, "실패한 예매 본문이 남지 않음");

            long savedAfter = readValue(countSavedSeats, Long.class, fixture.a1(), fixture.a2());
            check(savedAfter == savedBefore, "실패한 회차의 예매 좌석이 남지 않음");
            check(claimCount(held.holdId(), "HELD") == 2, "좌석 점유는 기존 임시 확보 상태 유지");
        } finally {
            // 검증에서 만든 트리거만 제거함
            executeUpdate("DROP TRIGGER " + trigger);
        }
        System.out.println("PASS 좌석 저장 실패 시 예매 전체 롤백");
    }

    // 저장 완료를 관찰한 뒤 응답을 읽지 않은 연결을 닫고 같은 요청 번호로 결과를 복구함
    private static void checkLostResponse(Fixture fixture) throws Exception {
        long showtime = addShowtime(fixture, "15:00:00");
        List<Long> seats = List.of(fixture.a1(), fixture.a2());
        SeatHoldResult held = hold(fixture.first(), showtime, seats);
        UUID requestId = UUID.randomUUID();
        var request = booking(fixture.first(), showtime, held.holdId(), seats, PaymentMethod.CARD, 24_000, requestId);
        try (Socket socket = new Socket()) {
            socket.connect(SERVER, 2_000);
            var output = new DataOutputStream(socket.getOutputStream());
            output.writeUTF(BookingProtocol.CREATE_BOOKING);
            BookingProtocol.writeCreateBookingRequest(output, request);
            output.flush();
            waitForCommit(request);
        }

        expireHold(held.holdId());
        var found = CLIENT.findBookingAttempt(fixture.first().sessionToken(), requestId.toString());
        check(found.status() == BookingAttemptResult.Status.CONFIRMED, "응답 유실 뒤 요청 번호로 저장 결과 조회");
        var replay = CLIENT.createBooking(request);
        check(replay.success() && found.booking().equals(replay.booking()), "만료 뒤에도 예매 상세와 금액이 동일함");
        check(bookingCount(request) == 1 && claimCount(held.holdId(), "CONFIRMED") == 2, "중복 예매 없이 두 좌석 유지");

        var changedMethod = booking(fixture.first(), showtime, held.holdId(), seats, PaymentMethod.KAKAO_PAY, 24_000, requestId);
        var changedSeats = booking(fixture.first(), showtime, held.holdId(), List.of(fixture.a1(), fixture.a3()),
                PaymentMethod.CARD, 24_000, requestId);
        check(CLIENT.createBooking(changedMethod).errorCode() == BookingErrorCode.INVALID_INPUT, "같은 번호의 다른 수단 거절");
        check(CLIENT.createBooking(changedSeats).errorCode() == BookingErrorCode.INVALID_INPUT, "같은 번호의 다른 좌석 거절");
        var foreign = CLIENT.findBookingAttempt(fixture.second().sessionToken(), requestId.toString());
        check(foreign.status() == BookingAttemptResult.Status.NOT_CONFIRMED, "다른 회원에게 예매를 공개하지 않음");
        verifyStoredBooking(request, found.booking());
        System.out.println("PASS 저장 직후 응답 유실, 재확정, 변경 요청 거절, 타 회원 조회 보호");
    }

    // 같은 요청 번호로 저장한 수단과 다섯 가지 금액 값을 직접 읽어 응답과 비교함
    private static void verifyStoredBooking(CreateBookingRequest request, BookingDetail detail) throws SQLException {
        // 확보 번호로 저장된 예매를 조회해 좌석 확정 응답이 DB와 일치하는지 확인함
        String sql = """
                SELECT booking_no, payment_method, unit_price, base_amount, discount_amount, total_amount, discount_rate
                FROM bookings
                WHERE hold_id = ?
                  AND request_key = ?
                """;
        try (var connection = DbConnection.open(); var statement = connection.prepareStatement(sql)) {
            bind(statement, request.holdId(), request.requestId().toString());
            try (var rows = statement.executeQuery()) {
                check(rows.next(), "예매 행 조회");
                check(detail.summary().bookingNumber().equals(rows.getString("booking_no")), "저장된 예매번호 확인");
                check(detail.paymentMethod().name().equals(rows.getString("payment_method")), "저장된 결제수단 확인");
                var stored = new PriceQuote(rows.getInt("unit_price"), rows.getInt("base_amount"),
                        rows.getInt("discount_amount"), rows.getInt("total_amount"), rows.getInt("discount_rate"));
                check(detail.priceQuote().equals(stored), "저장된 금액과 응답 비교");
            }
        }
    }

    // 다른 DB 연결에서 예매를 읽을 수 있게 될 때까지 응답을 소비하지 않고 기다림
    private static void waitForCommit(CreateBookingRequest request) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            boolean committed = bookingCount(request) == 1;
            if (committed) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("확정 요청의 커밋을 확인하지 못했습니다.");
    }

    // 요청 번호로 저장된 예매 수를 확인함
    private static long bookingCount(CreateBookingRequest request) throws SQLException {
        // 해당 확보를 소유한 회원의 같은 요청 번호로 저장된 예매만 셈
        String sql = """
                SELECT COUNT(*)
                FROM bookings b
                JOIN seat_holds h
                  ON h.member_id = b.member_id
                WHERE h.hold_id = ?
                  AND b.request_key = ?
                """;
        return readValue(sql, Long.class, request.holdId(), request.requestId().toString());
    }

    // 확보 번호 아래에 해당 상태의 좌석이 몇 개 남았는지 확인함
    private static long claimCount(long holdId, String state) throws SQLException {
        // 확정된 점유는 만료 시각이 비어 있는 경우만 셈
        String sql = """
                SELECT COUNT(*)
                FROM seat_claims
                WHERE hold_id = ?
                  AND claim_state = ?
                  AND (claim_state = 'HELD' OR expires_at IS NULL)
                """;
        return readValue(sql, Long.class, holdId, state);
    }

    // 해당 테스트의 이전 확보 기록을 만료 처리함
    private static void expireHold(long holdId) throws SQLException {
        // 기존 확보 만료를 기다리지 않고 늦게 도착한 요청을 검사함
        String sql = """
                UPDATE seat_holds
                SET expires_at = CURRENT_TIMESTAMP - INTERVAL 1 SECOND
                WHERE hold_id = ?
                """;
        executeUpdate(sql, holdId);
    }

    // 스키마의 영화 한 편을 쓰고 이번 실행에만 쓸 상영관·좌석·두 회원을 만듦
    private static Fixture createFixture() throws SQLException {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        // 다른 데이터를 수정할 필요가 없도록 seed에서 상영 중인 영화 하나를 읽음
        long movieId = readValue("SELECT MIN(id) FROM movies WHERE is_showing = TRUE", Long.class);
        // 반복 실행해도 이전 테스트와 좌석 점유가 겹치지 않는 상영관을 만듦
        long hall = insert("INSERT INTO auditoriums (name) VALUES (?)", "S7-" + suffix);
        // 동시 확보 검사에 사용할 A1, A2, A3 좌석을 만듦
        String seats = "INSERT INTO seats (auditorium_id, seat_row, seat_number) VALUES (?, 'A', ?)";
        long a1 = insert(seats, hall, 1);
        long a2 = insert(seats, hall, 2);
        long a3 = insert(seats, hall, 3);
        return new Fixture(movieId, hall, a1, a2, a3, login("a-" + suffix), login("b-" + suffix));
    }

    // 기존 회차의 시간과 무관하게 DB 기준 미래 회차를 만들어 테스트에 사용함
    private static long addShowtime(Fixture fixture, String time) throws SQLException {
        // 각 검사에서 지정한 시작 시각의 회차를 테스트 상영관에 추가함
        String sql = """
                INSERT INTO screenings (movie_id, auditorium_id, starts_at)
                VALUES (?, ?, TIMESTAMP(CURRENT_DATE + INTERVAL 3 DAY, ?))
                """;
        return insert(sql, fixture.movieId(), fixture.auditoriumId(), time);
    }

    // 실제 소켓으로 테스트 회원을 가입시키고 로그인 세션을 얻음
    private static LoginResult login(String username) {
        String email = username + "@example.test";
        check(AUTH.signUp(new SignUpRequest(email, TEST_PASSWORD, username)).success(), "테스트 회원 가입");
        LoginResult result = AUTH.login(new LoginRequest(email, TEST_PASSWORD));
        check(result.success(), "테스트 회원 로그인");
        return result;
    }

    // 좌석을 확보하고 이후 검사가 사용할 번호와 시각을 얻음
    private static SeatHoldResult hold(LoginResult user, long showtime, List<Long> seats) {
        SeatHoldResult held = CLIENT.holdSeats(holdRequest(user, showtime, seats));
        check(held.success(), "좌석 임시 확보, 오류 " + held.errorCode());
        return held;
    }

    // 확보 요청에 새 시도 번호를 붙임
    private static SeatHoldRequest holdRequest(LoginResult user, long showtime, List<Long> seats) {
        return new SeatHoldRequest(user.sessionToken(), UUID.randomUUID(), showtime, AUDIENCE, seats);
    }

    // 확정 또는 재시도에 사용할 결제 요청을 만듦
    private static CreateBookingRequest booking(LoginResult user, long showtime, long holdId, List<Long> seats,
                                                PaymentMethod method, int expectedTotal, UUID requestId) {
        return new CreateBookingRequest(user.sessionToken(), holdId, showtime, AUDIENCE,
                seats, method, expectedTotal, requestId);
    }

    // 테스트 전용 스키마인지 먼저 확인함
    private static void requireTestSchema() throws SQLException {
        try (var connection = DbConnection.open()) {
            boolean testSchema = TEST_SCHEMA.equals(connection.getCatalog());
            if (!testSchema) {
                throw new IllegalStateException("CINEMA_DB_URL에 테스트 스키마 " + TEST_SCHEMA + "을 지정해 주세요.");
            }
        }
    }

    // 실행 중인 서버를 건드리지 않도록 테스트 포트를 먼저 확인함
    private static void requireFreePort() throws IOException {
        try (var probe = new ServerSocket()) {
            probe.bind(SERVER);
        } catch (IOException error) {
            throw new IOException("5100 포트를 비운 뒤 검사를 다시 실행해 주세요.", error);
        }
    }

    // 같은 클래스 경로와 테스트 DB 환경 변수로 기존 ServerMain을 실행함
    private static Process startServer() throws IOException {
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        String executable = windows ? "java.exe" : "java";
        String java = Path.of(System.getProperty("java.home"), "bin", executable).toString();
        var process = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), ServerMain.class.getName());
        process.environment().put("CINEMA_SEAT_HOLD_SECONDS", "300");
        return process.inheritIO().start();
    }

    // 임시 서버가 요청을 받을 수 있을 때 테스트를 시작함
    private static void waitForServer(Process server) throws IOException, InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (server.isAlive() && System.nanoTime() < deadline) {
            try (var socket = new Socket()) {
                socket.connect(SERVER, 200);
                return;
            } catch (IOException error) {
                Thread.sleep(50);
            }
        }
        throw new IOException("테스트 소켓 서버를 시작하지 못했습니다.");
    }

    // 테스트에서 추가한 행의 자동 생성 번호를 읽음
    private static long insert(String sql, Object... values) throws SQLException {
        try (var connection = DbConnection.open();
             var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(statement, values);
            statement.executeUpdate();
            try (var keys = statement.getGeneratedKeys()) {
                check(keys.next(), "테스트 데이터의 생성 번호 조회");
                return keys.getLong(1);
            }
        }
    }

    // 테스트가 확인할 SQL 값 하나를 반환함
    private static <T> T readValue(String sql, Class<T> type, Object... values) throws SQLException {
        try (var connection = DbConnection.open(); var statement = connection.prepareStatement(sql)) {
            bind(statement, values);
            try (var rows = statement.executeQuery()) {
                check(rows.next(), "검증 쿼리의 행 확인");
                T value = rows.getObject(1, type);
                check(value != null, "검증 쿼리의 값 확인");
                return value;
            }
        }
    }

    // 테스트에서 지정한 행 변경 또는 트리거 설치·제거를 수행함
    private static void executeUpdate(String sql, Object... values) throws SQLException {
        try (var connection = DbConnection.open(); var statement = connection.prepareStatement(sql)) {
            bind(statement, values);
            statement.executeUpdate();
        }
    }

    // 테스트 SQL에 값을 인자 순서대로 넣음
    private static void bind(PreparedStatement statement, Object... values) throws SQLException {
        for (int index = 0; index < values.length; index++) {
            statement.setObject(index + 1, values[index]);
        }
    }

    // 검증에 실패하면 확인할 항목의 이름을 출력하고 실행을 중단함
    private static void check(boolean condition, String description) {
        if (!condition) {
            throw new AssertionError(description);
        }
    }
}
