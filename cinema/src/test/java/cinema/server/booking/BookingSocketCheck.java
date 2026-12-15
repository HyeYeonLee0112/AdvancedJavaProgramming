package cinema.server.booking;

import cinema.client.transport.AuthClient;
import cinema.client.transport.BookingClient;
import cinema.client.transport.SocketAdminClient;
import cinema.client.transport.SocketAuthClient;
import cinema.client.transport.SocketBookingClient;
import cinema.client.transport.SeatSubscription;
import cinema.client.transport.SocketMovieClient;
import cinema.dto.admin.AdminErrorCode;
import cinema.dto.admin.RegisterMovieRequest;
import cinema.dto.admin.ScreeningConflict;
import cinema.dto.auth.LoginRequest;
import cinema.dto.auth.LoginResult;
import cinema.dto.auth.SignUpRequest;
import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.BookingAttemptResult;
import cinema.dto.booking.BookingDetail;
import cinema.dto.booking.BookingDetail.BookingStatus;
import cinema.dto.booking.BookingErrorCode;
import cinema.dto.booking.CreateBookingRequest;
import cinema.dto.booking.PaymentMethod;
import cinema.dto.booking.PriceQuote;
import cinema.dto.booking.QuoteErrorCode;
import cinema.dto.booking.QuoteRequest;
import cinema.dto.booking.ReleaseSeatHoldRequest;
import cinema.dto.booking.SeatHoldErrorCode;
import cinema.dto.booking.SeatHoldRequest;
import cinema.dto.booking.SeatHoldResult;
import cinema.dto.movie.MovieErrorCode;
import cinema.dto.movie.SeatInfo;
import cinema.dto.movie.SeatMapErrorCode;
import cinema.dto.movie.SeatMapResult;
import cinema.dto.movie.SeatStatus;
import cinema.dto.movie.ShowtimeQuery;
import cinema.dto.movie.TimeBand;
import cinema.protocol.BookingProtocol;
import cinema.protocol.SeatPushProtocol;
import cinema.server.ServerMain;
import cinema.server.admin.AdminMovieTimeCheck;
import cinema.server.auth.AuthService;
import cinema.server.db.DbConnection;
import cinema.server.db.TransactionManager;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

// 좌석 확보·결제, 예매 조회·취소와 영화 판매 기간을 실제 소켓과 MySQL에서 검사함
// cinema_s7_test에 members.sql → member_roles.sql → movies.sql → movie_end_date.sql을 적용함
// 이어서 showtimes.sql → seat_holds.sql → bookings.sql → screening_schedule.sql을 적용함
// Eclipse 실행 설정에 CINEMA_DB_URL, CINEMA_DB_USER, CINEMA_DB_PASSWORD를 지정하고 5100·5101 포트를 비워 둠
// DB 계정에 테스트 스키마의 읽기·쓰기 및 TRIGGER 권한이 있어야 함
// 이 검사가 서버를 별도로 실행하며 테스트 회원과 상영관·회차는 확인용으로 테스트 DB에 남김
public final class BookingSocketCheck {
    private static final String TEST_SCHEMA = "cinema_s7_test";
    private static final InetSocketAddress SERVER = new InetSocketAddress("127.0.0.1", 5100);
    private static final AudienceCounts AUDIENCE = new AudienceCounts(1, 1, 0, 0);
    private static final String TEST_PASSWORD = "s7-test-password";
    private static final AuthClient AUTH = new SocketAuthClient();
    private static final SocketAdminClient ADMIN = new SocketAdminClient();
    private static final BookingClient CLIENT = new SocketBookingClient();

    // 매 실행마다 만든 테스트 회원과 상영관, 좌석 번호를 묶음
    private record Fixture(long movieId, long auditoriumId, long a1, long a2, long a3,
                           LoginResult first, LoginResult second) {}

    // 취소 검증에서 좌석 점유를 대조할 결제 요청과 확정 당시 예매 정보를 보관함
    private record HistoryBooking(CreateBookingRequest request, BookingDetail detail) {}

    // 테스트용 DB와 포트를 확인하고 임시 서버에서 검사를 실행함
    public static void main(String[] args) throws Exception {
        requireTestSchema();
        requireFreePort();
        // JVM은 한국 시간으로 두고 MySQL 세션을 UTC와 한국 시간으로 각각 설정해 실행함
        boolean expiryOnly = args.length == 1 && "--seat-expiry".equals(args[0]);
        if (expiryOnly) {
            checkSeatExpiry();
            return;
        }
        checkTransactionFailure();
        Process server = startServer(300);
        try {
            waitForServer(server);
            Fixture fixture = createFixture("S7");
            checkMovieSummary(fixture);
            checkQuoteFailures(fixture);
            checkPaymentMethods(fixture);
            checkConcurrentHolds(fixture);
            checkDeclineAndRetry(fixture);
            checkReassignedSeats(fixture, true);
            checkReassignedSeats(fixture, false);
            checkRollback(fixture);
            checkLostResponse(fixture);
            System.out.println("PASS S7 소켓·MySQL 통합 검증");

            Fixture historyFixture = createFixture("S09");
            checkHistoryReads(historyFixture);
            checkCancelAndRetry(historyFixture);
            checkCancellationRollback(historyFixture);
            System.out.println("PASS S09 소켓·MySQL 통합 검증");
            checkSalePeriod(createFixture("S13"));
            checkAdminSales();
            checkReplacedShowtime(createFixture("S14"));
            checkSeatPush(createFixture("Push"));
        } finally {
            stopServer(server);
        }
    }

    // 만료 복원 검사에서 같은 포트를 다시 사용할 수 있도록 임시 서버 종료를 기다림
    private static void stopServer(Process server) throws InterruptedException {
        server.destroy();
        boolean stillRunning = !server.waitFor(5, TimeUnit.SECONDS);
        if (stillRunning) {
            server.destroyForcibly();
            check(server.waitFor(5, TimeUnit.SECONDS), "검사 서버 종료");
        }
    }

    // 복구 도중 오류가 발생해도 서비스가 처음 던진 예외를 그대로 받는지 확인함
    private static void checkTransactionFailure() throws SQLException {
        var original = new IllegalStateException("검사용 업무 오류");
        try (TransactionManager transaction = TransactionManager.begin()) {
            Connection connection = transaction.connection();
            check(!connection.getAutoCommit(), "자동 저장 비활성화");
            check(connection.getTransactionIsolation() == Connection.TRANSACTION_READ_COMMITTED, "격리 수준 유지");

            // 검사 전용 연결을 먼저 닫아서 예외 발생 후 롤백까지 실패하는 상황을 재현함
            connection.close();
            throw original;
        } catch (IllegalStateException failure) {
            check(failure == original, "최초 업무 예외 보존");
            Throwable[] suppressed = failure.getSuppressed();
            check(suppressed.length == 1 && suppressed[0] instanceof SQLException, "롤백 오류를 추가 예외로 보존");
        }
        System.out.println("PASS 트랜잭션 설정과 롤백 실패 시 최초 예외 보존");
    }

    // 클라이언트의 입력 검사와 별도로 서버가 잘못된 요청과 마감 회차를 구분하는지 확인함
    private static void checkQuoteFailures(Fixture fixture) throws SQLException {
        // 클라이언트가 전송 전에 거르는 잘못된 회차 번호와 인원은 서비스에 직접 전달함
        var service = new QuoteService();
        var invalidId = service.getQuote(new QuoteRequest(0, AUDIENCE));
        check(invalidId.errorCode() == QuoteErrorCode.INVALID_INPUT, "잘못된 회차 번호 거절");
        var noAudience = service.getQuote(new QuoteRequest(1, new AudienceCounts(0, 0, 0, 0)));
        check(noAudience.errorCode() == QuoteErrorCode.INVALID_INPUT, "0명 견적 거절");

        // 실제 소켓을 통해 조회 실패 사유가 클라이언트까지 유지되는지 확인함
        var missing = CLIENT.getQuote(new QuoteRequest(Long.MAX_VALUE, AUDIENCE));
        check(missing.errorCode() == QuoteErrorCode.SHOWTIME_NOT_FOUND, "존재하지 않는 회차 구분");
        // 컴퓨터 간 시각 차이에 영향받지 않도록 DB 기준으로 이미 시작한 회차를 생성함
        String sql = """
                INSERT INTO screenings (movie_id, auditorium_id, starts_at)
                VALUES (?, ?, CURRENT_TIMESTAMP - INTERVAL 1 MINUTE)
                """;
        long started = insert(sql, fixture.movieId(), fixture.auditoriumId());
        var closed = CLIENT.getQuote(new QuoteRequest(started, AUDIENCE));
        check(closed.errorCode() == QuoteErrorCode.SHOWTIME_CLOSED, "시작한 회차 견적 거절");
        System.out.println("PASS 금액 조회 입력 검증, 회차 없음과 마감 구분");
    }

    // 목록과 상세의 기본 영화 정보가 같은지 실제 소켓 응답으로 비교함
    private static void checkMovieSummary(Fixture fixture) {
        var movies = new SocketMovieClient();
        var list = movies.listMovies();
        var detail = movies.getMovie(fixture.movieId());
        check(list.success() && detail.success(), "영화 목록과 상세 조회 성공");
        check(list.movies().contains(detail.movie().summary()), "목록과 상세의 영화 기본 정보 일치");
    }

    // 개봉 전과 종영 후의 영화는 목록과 직접 상세 요청에서 모두 제외되는지 확인함
    private static void checkHiddenMovie(SocketMovieClient movies, long movieId) {
        var list = movies.listMovies();
        boolean hidden = list.movies().stream().noneMatch(movie -> movie.movieId() == movieId);
        check(list.success() && hidden, "판매 기간 밖의 영화 목록 제외");
        check(movies.getMovie(movieId).errorCode() == MovieErrorCode.MOVIE_NOT_FOUND, "상세 직접 조회 거절");
    }

    // 종영일 다음 날 회차와 확보 후 변경된 판매 기간을 고객 요청마다 다시 검사함
    private static void checkSalePeriod(Fixture fixture) throws SQLException {
        var movies = new SocketMovieClient();
        long movieId = fixture.movieId();
        // DB 기준으로 검사 날짜를 고정해 자정을 넘기는 마지막 회차를 준비함
        LocalDate today = readValue("SELECT CURRENT_DATE", LocalDate.class);
        LocalDate lastDay = today.plusDays(3);
        LocalDate nextDay = lastDay.plusDays(1);
        String add = """
                INSERT INTO screenings (movie_id, auditorium_id, starts_at)
                VALUES (?, ?, ?)
                """;
        long last = insert(add, movieId, fixture.auditoriumId(), lastDay.atTime(23, 0));
        long later = insert(add, movieId, fixture.auditoriumId(), nextDay.atTime(2, 0));
        // 다른 테스트의 작품이나 기존 영화는 수정하지 않고 전용 영화만 변경함
        String dates = """
                UPDATE movies
                SET release_date = ?, end_date = ?
                WHERE id = ?
                """;
        executeUpdate(dates, today.plusDays(1), null, movieId);
        checkHiddenMovie(movies, movieId);
        check(movies.getSeatMap(last).errorCode() == SeatMapErrorCode.SHOWTIME_NOT_FOUND, "개봉 전 좌석 거절");
        executeUpdate(dates, today.minusDays(2), today.minusDays(1), movieId);
        checkHiddenMovie(movies, movieId);
        executeUpdate(dates, today, lastDay, movieId);
        checkMovieSummary(fixture);

        var finalShows = movies.listShowtimes(new ShowtimeQuery(movieId, lastDay, TimeBand.ALL));
        check(finalShows.success() && finalShows.showtimes().size() == 1, "종영 당일 회차 포함");
        var show = finalShows.showtimes().getFirst();
        check(show.showtimeId() == last && show.endsAt().toLocalDate().equals(nextDay), "심야 회차 시작일 기준");
        var query = new ShowtimeQuery(movieId, nextDay, TimeBand.ALL);
        var excluded = movies.listShowtimes(query);
        check(excluded.success() && excluded.showtimes().isEmpty(), "종영 다음 날 회차 제외");
        check(movies.getSeatMap(later).errorCode() == SeatMapErrorCode.SHOWTIME_NOT_FOUND, "좌석 조회 거절");
        var quote = new QuoteRequest(later, AUDIENCE);
        check(CLIENT.getQuote(quote).errorCode() == QuoteErrorCode.SHOWTIME_NOT_FOUND, "금액 조회 거절");
        var seats = List.of(fixture.a1(), fixture.a2());
        var rejected = CLIENT.holdSeats(holdRequest(fixture.first(), later, seats));
        check(rejected.errorCode() == SeatHoldErrorCode.SHOWTIME_NOT_FOUND, "좌석 확보 거절");

        // 연장 후 좌석을 확보했더라도 결제 직전에 종영일이 단축되면 확정을 막아야 함
        executeUpdate(dates, today, nextDay, movieId);
        check(movies.listShowtimes(query).showtimes().size() == 1, "연장한 회차 노출");
        checkSeatMap(fixture, later, SeatStatus.AVAILABLE);
        var held = hold(fixture.first(), later, seats);
        int total = CLIENT.getQuote(quote).quote().totalAmount();
        var request = booking(fixture.first(), later, held.holdId(), seats, PaymentMethod.CARD, total, UUID.randomUUID());
        executeUpdate(dates, today, lastDay, movieId);
        check(CLIENT.createBooking(request).errorCode() == BookingErrorCode.SHOWTIME_NOT_FOUND, "단축 후 결제 거절");
        check(bookingCount(request) == 0, "판매 중단 회차에 예매가 저장되지 않음");

        // 신규 판매 조건이 과거 티켓 조회·확정 재시도·취소에 적용되지 않는지 확인함
        var ticket = bookForHistory(fixture.first(), last, seats);
        String number = ticket.detail().summary().bookingNumber();
        String token = fixture.first().sessionToken();
        executeUpdate(dates, today.minusDays(2), today.minusDays(1), movieId);
        check(CLIENT.createBooking(ticket.request()).success(), "기존 확정 요청의 결과 복구");
        check(bookingCount(ticket.request()) == 1, "기존 예매 중복 방지");
        check(CLIENT.listMyBookings(token).bookings().size() == 1, "종영 후 내역 유지");
        check(CLIENT.getMyBooking(token, number).success(), "종영 후 티켓 조회");
        check(CLIENT.cancelBooking(token, number).success(), "판매 종료와 기존 예매 취소 분리");
        System.out.println("PASS S13 판매 기간과 자정 경계, 확보 후 단축, 종영 후 내역·취소");
    }

    // 이번 검사에서 가입한 회원에게만 관리자 권한을 부여하고 실패해도 원래 권한으로 되돌림
    private static void checkAdminSales() throws Exception {
        String email = "s13-" + UUID.randomUUID() + "@example.test";
        var account = AUTH.signUp(new SignUpRequest(email, TEST_PASSWORD, "영화 관리 검사"));
        check(account.success(), "테스트 관리자 가입");
        // 별도 테스트 DB에 방금 만든 회원 번호만 지정함
        String changeRole = "UPDATE members SET member_role = ? WHERE id = ?";
        var permissions = createFixture("S13-auth");
        checkDeniedCommands(permissions.first().sessionToken(), permissions.movieId(), AdminErrorCode.ACCESS_DENIED);
        executeUpdate(changeRole, "ADMIN", account.memberId());
        try {
            var admin = AUTH.loginAdmin(new LoginRequest(email, TEST_PASSWORD));
            check(admin.success(), "테스트 관리자 로그인 " + admin.errorCode());
            String token = admin.sessionToken();
            try {
                check(ADMIN.retireMovie(token, 0).errorCode() == AdminErrorCode.INVALID_INPUT, "0번 영화 거절");
                check(ADMIN.retireMovie(token, Long.MAX_VALUE).errorCode() == AdminErrorCode.MOVIE_NOT_FOUND,
                        "존재하지 않는 영화 구분");
                checkConfirmedTickets(token, createFixture("S13-sale"));
                checkMidnightTicket(createFixture("S13-night"));
                for (SaleOrder order : SaleOrder.values()) {
                    checkConcurrentSale(token, createFixture("S13-race"), order);
                }
                // 로그인 당시 관리자였어도 권한 회수 직후의 요청은 네 가지 모두 거절해야 함
                executeUpdate(changeRole, "CUSTOMER", account.memberId());
                checkDeniedCommands(token, permissions.movieId(), AdminErrorCode.ACCESS_DENIED);
            } finally {
                AUTH.logout(token);
            }
            checkDeniedCommands(token, permissions.movieId(), AdminErrorCode.SESSION_EXPIRED);
            System.out.println("PASS S13 일반 회원·권한 회수·로그아웃 후 관리자 명령 네 가지 거절");
        } finally {
            executeUpdate(changeRole, "CUSTOMER", account.memberId());
        }
    }

    // 관리자 소켓으로 기간을 변경하고 고객이 볼 수 있는 마지막 심야 회차와 다음 날 회차를 대조함
    private static void checkConfirmedTickets(String token, Fixture fixture) throws SQLException {
        long movie = fixture.movieId();
        var movies = new SocketMovieClient();
        // DB 기준 오늘을 한 번만 읽어 두 회차의 날짜를 정함
        LocalDate lastDay = readValue("SELECT CURRENT_DATE", LocalDate.class).plusDays(1);
        LocalDate nextDay = lastDay.plusDays(1);
        // 120분짜리 영화가 익일 01시에 끝나고 한 시간 뒤 다음 회차가 시작하도록 배치함
        String add = "INSERT INTO screenings (movie_id, auditorium_id, starts_at) VALUES (?, ?, ?)";
        long last = insert(add, movie, fixture.auditoriumId(), lastDay.atTime(23, 0));
        long later = insert(add, movie, fixture.auditoriumId(), nextDay.atTime(2, 0));
        check(ADMIN.updateEndDate(token, movie, lastDay).success(), "마지막 상영일 지정");
        var midnight = movies.listShowtimes(new ShowtimeQuery(movie, lastDay, TimeBand.ALL));
        check(midnight.success() && midnight.showtimes().size() == 1, "종영일 심야 회차 유지");
        check(midnight.showtimes().getFirst().endsAt().equals(nextDay.atTime(1, 0)), "익일 01시 종료");
        var query = new ShowtimeQuery(movie, nextDay, TimeBand.ALL);
        var hidden = movies.listShowtimes(query);
        check(hidden.success() && hidden.showtimes().isEmpty(), "익일 시작 회차 제외");
        check(ADMIN.updateEndDate(token, movie, nextDay).success(), "종영일 연장");
        var opened = movies.listShowtimes(query);
        check(opened.success() && opened.showtimes().size() == 1, "연장한 날짜의 회차 조회");
        check(movies.getSeatMap(later).success(), "연장 후 좌석 조회");

        checkTwoBookings(token, fixture, later, nextDay);
        check(movies.getSeatMap(later).errorCode() == SeatMapErrorCode.SHOWTIME_NOT_FOUND, "단축 후 좌석 제외");

        // 확정 전의 좌석 확보는 판매 종료를 막지 않으며 이후 결제 요청은 거절해야 함
        var seats = List.of(fixture.a1(), fixture.a2());
        var held = hold(fixture.first(), last, seats);
        var request = booking(fixture.first(), last, held.holdId(), seats,
                PaymentMethod.CARD, 21_600, UUID.randomUUID());
        check(ADMIN.retireMovie(token, movie).success(), "임시 확보만 있으면 즉시 종영 허용");
        check(CLIENT.createBooking(request).errorCode() == BookingErrorCode.SHOWTIME_NOT_FOUND, "종영 후 결제 거절");
        check(bookingCount(request) == 0, "종영 후 예매 미생성");
        System.out.println("PASS S13 종영일 연장·단축, 확정 예매 두 건의 충돌·취소와 임시 확보 후 종영");
    }

    // 같은 회차의 확정 예매가 두 건이어도 한 회차만 표시하고 마지막 표까지 취소해야 단축을 허용함
    private static void checkTwoBookings(String token, Fixture fixture, long later, LocalDate nextDay)
            throws SQLException {
        long movie = fixture.movieId();
        LocalDate lastDay = nextDay.minusDays(1);
        // 테스트 상영관에 네 번째 좌석을 추가해 두 회원이 각각 두 좌석을 결제할 수 있게 함
        long a4 = insert("INSERT INTO seats (auditorium_id, seat_row, seat_number) VALUES (?, 'A', 4)",
                fixture.auditoriumId());
        var first = bookForHistory(fixture.first(), later, List.of(fixture.a1(), fixture.a2()));
        var second = bookForHistory(fixture.second(), later, List.of(fixture.a3(), a4));
        // 고객이 실제로 예매한 관의 이름과 거절 응답의 관 이름을 비교함
        String hall = readValue("SELECT name FROM auditoriums WHERE auditorium_id = ?", String.class,
                fixture.auditoriumId());
        var expected = new ScreeningConflict(later, nextDay.atTime(2, 0), hall);
        var shortened = ADMIN.updateEndDate(token, movie, lastDay);
        check(shortened.errorCode() == AdminErrorCode.ACTIVE_BOOKINGS, "확정 예매가 있으면 단축 거절");
        check(shortened.conflicts().equals(List.of(expected)), "차단 회차 번호·시각·상영관 중복 없이 반환");
        // 저장을 거절한 뒤에도 이전 종영일이 남아 있는지 확인함
        String dateSql = "SELECT end_date FROM movies WHERE id = ?";
        check(nextDay.equals(readValue(dateSql, LocalDate.class, movie)), "거절 후 기존 종영일 보존");

        String firstNumber = first.detail().summary().bookingNumber();
        String secondNumber = second.detail().summary().bookingNumber();
        check(CLIENT.cancelBooking(fixture.first().sessionToken(), firstNumber).success(), "첫 번째 표 취소");
        var blocked = ADMIN.retireMovie(token, movie);
        check(blocked.errorCode() == AdminErrorCode.ACTIVE_BOOKINGS
                && blocked.conflicts().equals(List.of(expected)), "한 건만 남아도 즉시 종영 거절");
        check(CLIENT.cancelBooking(fixture.second().sessionToken(), secondNumber).success(), "두 번째 표 취소");
        check(ADMIN.updateEndDate(token, movie, lastDay).success(), "마지막 표 취소 후 단축 허용");
        check(savedBookingStatus(firstNumber) == BookingStatus.CANCELLED
                && savedBookingStatus(secondNumber) == BookingStatus.CANCELLED, "두 건의 취소 내역 유지");
    }

    // 다음 날 새벽까지 상영하는 별도 회차에 확정 표를 만든 뒤 실제 종영 검사 쿼리를 실행함
    private static void checkMidnightTicket(Fixture fixture) throws SQLException {
        long showtime = addShowtime(fixture, "23:00:00");
        bookForHistory(fixture.first(), showtime, List.of(fixture.a1(), fixture.a2()));
        // 테스트 회차를 편성한 DB에서 정확한 시작일과 시작 시각을 가져옴
        String sql = "SELECT starts_at FROM screenings WHERE screening_id = ?";
        LocalDateTime start = readValue(sql, LocalDateTime.class, showtime);
        AdminMovieTimeCheck.checkMidnight(fixture.movieId(), showtime, start);
    }

    // 순서를 정하지 않은 검사와 양쪽이 각각 먼저 처리되는 검사를 구분함
    private enum SaleOrder {
        ANY,           // 두 요청을 제약 없이 동시에 실행함
        BOOKING_FIRST, // 영화 행을 잠가 관리자의 변경을 대기시킴
        ADMIN_FIRST    // 회원 행을 잠가 고객의 결제를 대기시킴
    }

    // 같은 회차에 결제와 종영일 단축을 동시에 보내고 먼저 저장된 결과만 유효한지 확인함
    private static void checkConcurrentSale(String token, Fixture fixture, SaleOrder order) throws Exception {
        long showtime = addShowtime(fixture, "23:00:00");
        var seats = List.of(fixture.a1(), fixture.a2());
        var held = hold(fixture.first(), showtime, seats);
        var request = booking(fixture.first(), showtime, held.holdId(), seats,
                PaymentMethod.CARD, 21_600, UUID.randomUUID());
        // 회차 시작일의 하루 전으로 단축하면 해당 회차는 판매할 수 없음
        String daySql = "SELECT DATE(starts_at) FROM screenings WHERE screening_id = ?";
        LocalDate cutoff = readValue(daySql, LocalDate.class, showtime).minusDays(1);
        var start = new CyclicBarrier(2);
        try (var clients = Executors.newFixedThreadPool(2); var gate = TransactionManager.begin()) {
            // 임의의 지연 시간에 의존하지 않고 두 요청 중 한쪽이 먼저 접근하는 행만 잠금 처리함
            boolean bookingFirst = order == SaleOrder.BOOKING_FIRST;
            boolean adminFirst = order == SaleOrder.ADMIN_FIRST;
            if (bookingFirst) {
                // 관리자만 변경을 위해 잠그는 영화 행을 테스트 연결에서 먼저 잠금 처리함
                String lock = "SELECT id FROM movies WHERE id = ? FOR UPDATE";
                try (var statement = gate.connection().prepareStatement(lock)) {
                    statement.setLong(1, fixture.movieId());
                    try (var rows = statement.executeQuery()) {
                        check(rows.next(), "변경할 영화 잠금");
                    }
                }
            } else if (adminFirst) {
                check(SeatHoldDao.lockMember(gate.connection(), fixture.first().memberId()), "결제 회원 잠금");
            }
            var bookingTask = clients.submit(() -> {
                start.await(3, TimeUnit.SECONDS);
                return CLIENT.createBooking(request);
            });
            var adminTask = clients.submit(() -> {
                start.await(3, TimeUnit.SECONDS);
                return ADMIN.updateEndDate(token, fixture.movieId(), cutoff);
            });
            // 먼저 실행한 쪽의 응답을 받은 뒤 테스트 연결의 잠금을 풀어 대기 중인 요청을 진행함
            if (bookingFirst) {
                check(bookingTask.get(8, TimeUnit.SECONDS).success(), "예매 우선 처리");
            } else if (adminFirst) {
                check(adminTask.get(8, TimeUnit.SECONDS).success(), "종영일 단축 우선 처리");
            }
            gate.finish(false);
            var booked = bookingTask.get(8, TimeUnit.SECONDS);
            var shortened = adminTask.get(8, TimeUnit.SECONDS);
            check(booked.success() != shortened.success(), "예매 확정과 종영일 단축 중 하나만 성공");

            // 두 응답과 실제 예매 건수·종영일을 대조해 한쪽만 저장됐는지 확인함
            String dateSql = "SELECT end_date IS NULL FROM movies WHERE id = ?";
            boolean confirmedFirst = booked.success();
            if (confirmedFirst) {
                check(shortened.errorCode() == AdminErrorCode.ACTIVE_BOOKINGS, "확정 후 단축 거절");
                check(shortened.conflicts().size() == 1 && shortened.conflicts().getFirst().showtimeId() == showtime,
                        "결제한 회차를 단축 불가 사유로 반환");
                check(bookingCount(request) == 1, "확정 표 한 건 유지");
                check(readValue(dateSql, Boolean.class, fixture.movieId()), "종영일 미정 유지");
            } else {
                check(booked.errorCode() == BookingErrorCode.SHOWTIME_NOT_FOUND, "단축 후 결제 거절");
                check(bookingCount(request) == 0, "단축된 회차의 예매 없음");
                // 단축 요청이 먼저 저장됐다면 지정한 날짜와 일치해야 함
                String endSql = "SELECT end_date FROM movies WHERE id = ?";
                check(cutoff.equals(readValue(endSql, LocalDate.class, fixture.movieId())), "단축 날짜 저장");
            }
            String first = confirmedFirst ? "예매 확정" : "종영일 단축";
            System.out.println("PASS S13 고객 결제와 관리자 단축 동시 요청 " + order + " · " + first + " 우선");
        }
    }

    // 유효한 등록값과 실제 영화 번호를 보내 입력 오류와 권한 거절을 구분하고 저장 여부를 대조함
    private static void checkDeniedCommands(String token, long movie, AdminErrorCode expected) throws SQLException {
        // 거절된 등록 요청이 사용자에게 실패로 보이면서 DB에는 남는 경우를 검사함
        String countSql = "SELECT COUNT(*) FROM movies";
        long before = readValue(countSql, Long.class);
        LocalDate today = LocalDate.now();
        var request = new RegisterMovieRequest("권한 검사", "드라마", "전체 관람가", 120, today, null, "");
        check(ADMIN.listMovies(token).errorCode() == expected, "목록 거절 " + expected);
        check(ADMIN.registerMovie(token, request).errorCode() == expected, "등록 거절 " + expected);
        check(ADMIN.updateEndDate(token, movie, today.plusDays(7)).errorCode() == expected, "종영일 변경 거절 " + expected);
        check(ADMIN.retireMovie(token, movie).errorCode() == expected, "즉시 종영 거절 " + expected);
        check(readValue(countSql, Long.class) == before, "거절된 영화 등록이 저장되지 않음");
        // 기간 변경과 즉시 종영이 모두 거절되면 초기 판매 상태가 유지돼야 함
        String unchanged = "SELECT is_showing AND end_date IS NULL FROM movies WHERE id = ?";
        check(readValue(unchanged, Boolean.class, movie), "거절 후 판매 상태 유지");
    }

    // 같은 배치에서 선택한 두 좌석의 상태만 바뀌고 나머지는 빈 좌석인지 확인함
    private static void checkSeatMap(Fixture fixture, long showtime, SeatStatus status) {
        var map = new SocketMovieClient().getSeatMap(showtime);
        List<SeatInfo> expected = List.of(
                new SeatInfo(fixture.a1(), "A", 1, status),
                new SeatInfo(fixture.a2(), "A", 2, status),
                new SeatInfo(fixture.a3(), "A", 3, SeatStatus.AVAILABLE));
        check(map.success() && map.seats().equals(expected), "좌석 배치와 상태 일치 " + status);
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
            checkSeatMap(fixture, showtime, SeatStatus.AVAILABLE);
            SeatHoldResult held = hold(fixture.first(), showtime, seats);
            checkSeatMap(fixture, showtime, SeatStatus.HELD);
            var request = booking(fixture.first(), showtime, held.holdId(), seats, method, total, UUID.randomUUID());
            var result = CLIENT.createBooking(request);
            check(result.success(), "모의 승인 " + method);
            BookingDetail detail = result.booking();
            check(detail.paymentMethod() == method && expected.equals(detail.priceQuote()), "결제수단과 확정 금액 " + method);
            List<Long> bookedSeats = detail.summary().seats().stream().map(BookingDetail.BookedSeat::seatId).toList();
            check(bookedSeats.equals(seats), "요청한 좌석 두 개가 응답에 포함됨");
            check(bookingCount(request) == 1, "결제 요청당 예매 한 건");
            verifyStoredBooking(request, detail);
            checkSeatMap(fixture, showtime, SeatStatus.CONFIRMED);
            var stored = CLIENT.getMyBooking(fixture.first().sessionToken(), detail.summary().bookingNumber());
            check(stored.success() && detail.equals(stored.booking()), "최초 확정과 재조회 상세 전체 일치 " + method);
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
        // 별도 프로세스의 서버와 세션을 공유하지 않으므로 같은 테스트 회원으로 여기서도 로그인함
        var localAuth = new AuthService();
        String email = fixture.first().displayName() + "@example.test";
        var localLogin = localAuth.login(new LoginRequest(email, TEST_PASSWORD));
        check(localLogin.success() && localLogin.memberId().equals(fixture.first().memberId()), "거절 검증용 회원 확인");
        var first = booking(localLogin, showtime, held.holdId(), seats, PaymentMethod.CARD, 24_000, UUID.randomUUID());
        var decliningService = new BookingService(localAuth, new MockPaymentService(false));

        // 승인 거절보다 금액 검사가 먼저 실행되고 좌석은 그대로 유지되는지 확인함
        var outdated = booking(localLogin, showtime, held.holdId(), seats, PaymentMethod.CARD, 23_000, UUID.randomUUID());
        var changed = decliningService.createBooking(outdated);
        check(changed.errorCode() == BookingErrorCode.PRICE_CHANGED
                && changed.updatedQuote().totalAmount() == 24_000, "승인 전 서버 금액 재확인");
        check(bookingCount(outdated) == 0 && claimCount(held.holdId(), "HELD") == 2, "금액 변경 뒤 임시 점유 유지");

        var declined = decliningService.createBooking(first);
        check(declined.errorCode() == BookingErrorCode.PAYMENT_DECLINED, "모의 승인 거절 응답");
        check(bookingCount(first) == 0 && claimCount(held.holdId(), "HELD") == 2, "거절 뒤 예매 없음과 임시 점유 유지");

        // 이미 발급한 토큰도 로그아웃 후에는 확정과 결과 조회에 쓸 수 없는지 확인함
        localAuth.logout(localLogin.sessionToken());
        check(decliningService.createBooking(first).errorCode() == BookingErrorCode.SESSION_EXPIRED,
                "로그아웃 후 예매 확정 차단");
        var attempt = decliningService.findBookingAttempt(localLogin.sessionToken(), first.requestId());
        check(attempt.errorCode() == BookingErrorCode.SESSION_EXPIRED, "로그아웃 후 결제 결과 조회 차단");

        // 최초 확보 만료 시각이 승인 거절 뒤에도 유지됐는지 확인함
        String expiresSql = "SELECT expires_at FROM seat_holds WHERE hold_id = ?";
        LocalDateTime expiresAt = readValue(expiresSql, LocalDateTime.class, held.holdId());
        check(held.expiresAt().equals(expiresAt), "원래 확보 만료 시각 유지");
        var retry = booking(fixture.first(), showtime, held.holdId(), seats, PaymentMethod.CARD, 24_000, UUID.randomUUID());
        check(CLIENT.createBooking(retry).success(), "새 요청 번호로 같은 확보 재시도");
        System.out.println("PASS 금액 재검증, 승인 거절, 로그아웃 후 접근 차단과 재시도");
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

    // 새 클라이언트에서 예매를 다시 읽고 세션과 소유권에 맞는 응답을 확인함
    private static void checkHistoryReads(Fixture fixture) throws SQLException {
        String owner = fixture.first().sessionToken();
        String other = fixture.second().sessionToken();
        var empty = CLIENT.listMyBookings(owner);
        check(empty.success() && empty.bookings().isEmpty(), "예매가 없는 회원에게 빈 목록 성공을 반환함");
        check(CLIENT.listMyBookings(null).errorCode() == BookingErrorCode.SESSION_EXPIRED, "목록 조회는 로그인해야 함");

        List<Long> seats = List.of(fixture.a2(), fixture.a1());
        HistoryBooking older = bookForHistory(fixture.first(), addShowtime(fixture, "22:05:00"), seats);
        HistoryBooking newer = bookForHistory(fixture.first(), addShowtime(fixture, "22:10:00"), seats);
        HistoryBooking earliest = bookForHistory(fixture.first(), addShowtime(fixture, "22:12:00"), seats);
        String olderNumber = older.detail().summary().bookingNumber();
        String newerNumber = newer.detail().summary().bookingNumber();
        String earliestNumber = earliest.detail().summary().bookingNumber();

        // 두 예매의 저장 시각을 같게 만들어 예매 ID의 두 번째 정렬 기준을 확인함
        String updateBookedAt = """
                UPDATE bookings
                SET booked_at = ?
                WHERE member_id = ?
                  AND booking_no = ?
                """;
        LocalDateTime bookedAt = older.detail().summary().bookedAt();
        executeUpdate(updateBookedAt, bookedAt, fixture.first().memberId(), newerNumber);
        // 나중에 저장한 예매의 시각을 앞당겨 ID보다 저장 시각이 우선인지 확인함
        executeUpdate(updateBookedAt, bookedAt.minusMinutes(1), fixture.first().memberId(), earliestNumber);

        // 다른 로그인 세션과 소켓 클라이언트가 저장된 내역을 조회하는지 확인함
        String memberEmail = fixture.first().displayName() + "@example.test";
        LoginResult refreshed = AUTH.login(new LoginRequest(memberEmail, TEST_PASSWORD));
        check(refreshed.success(), "예매 확정 후 새 세션으로 다시 로그인함");
        BookingClient reopenedClient = new SocketBookingClient();
        var history = reopenedClient.listMyBookings(refreshed.sessionToken());
        check(history.success() && history.bookings().size() == 3, "재접속 뒤 본인 예매 세 건을 읽음");
        List<String> numbers = history.bookings().stream().map(BookingDetail.BookingSummary::bookingNumber).toList();
        check(numbers.equals(List.of(newerNumber, olderNumber, earliestNumber)),
                "저장 시각이 최신인 예매를 먼저 읽고 시각이 같으면 ID가 큰 순서로 반환함");

        var detail = reopenedClient.getMyBooking(refreshed.sessionToken(), newerNumber);
        check(detail.success() && detail.booking().summary().equals(history.bookings().getFirst()),
                "상세와 목록 응답의 관람 정보가 같음");
        check(detail.booking().summary().seats().equals(newer.detail().summary().seats()),
                "한 예매에 기록된 두 좌석을 함께 반환함");
        check(detail.booking().priceQuote().equals(newer.detail().priceQuote())
                && detail.booking().paymentMethod() == newer.detail().paymentMethod(),
                "확정 당시 심야 할인 금액과 결제수단을 복원함");

        var foreignHistory = CLIENT.listMyBookings(other);
        check(foreignHistory.success() && foreignHistory.bookings().isEmpty(), "다른 회원 목록에 본인 예매가 섞이지 않음");
        check(CLIENT.getMyBooking(other, newerNumber).errorCode() == BookingErrorCode.BOOKING_NOT_FOUND,
                "다른 회원의 예매 상세를 가림");
        check(CLIENT.cancelBooking(other, newerNumber).errorCode() == BookingErrorCode.BOOKING_NOT_FOUND,
                "다른 회원은 예매를 취소할 수 없음");
        check(CLIENT.getMyBooking(null, newerNumber).errorCode() == BookingErrorCode.SESSION_EXPIRED
                && CLIENT.cancelBooking(null, newerNumber).errorCode() == BookingErrorCode.SESSION_EXPIRED,
                "상세 조회와 취소도 로그인해야 함");
        check(savedBookingStatus(newerNumber) == BookingStatus.ACTIVE
                && claimCount(newer.request().holdId(), "CONFIRMED") == 2,
                "권한 없는 취소 뒤 상태와 좌석을 유지함");
        System.out.println("PASS S09 빈 목록, 재접속, 최신순, 상세 복원, 소유권 확인");
    }

    // 취소 응답이 유실된 뒤 다시 조회하고 풀린 좌석으로 재예매함
    private static void checkCancelAndRetry(Fixture fixture) throws Exception {
        long showtime = addShowtime(fixture, "22:15:00");
        List<Long> seats = List.of(fixture.a1(), fixture.a2());
        HistoryBooking original = bookForHistory(fixture.first(), showtime, seats);
        String number = original.detail().summary().bookingNumber();
        String owner = fixture.first().sessionToken();

        // DB에서 취소를 확인할 때까지 응답을 읽지 않은 소켓을 유지함
        try (Socket socket = new Socket()) {
            socket.connect(SERVER, 2_000);
            var output = new DataOutputStream(socket.getOutputStream());
            output.writeUTF(BookingProtocol.CANCEL_BOOKING);
            BookingProtocol.writeBookingNumberRequest(output, owner, number);
            output.flush();
            waitForCancellation(number);
        }

        var detail = CLIENT.getMyBooking(owner, number);
        check(detail.success() && detail.booking().summary().status() == BookingStatus.CANCELLED,
                "응답 유실 뒤 상세에서 취소 상태를 확인함");
        check(detail.booking().summary().seats().equals(original.detail().summary().seats())
                && detail.booking().priceQuote().equals(original.detail().priceQuote())
                && detail.booking().paymentMethod() == original.detail().paymentMethod(),
                "취소한 예매도 기존 좌석명과 결제 정보를 반환함");
        var history = CLIENT.listMyBookings(owner);
        boolean listedAsCancelled = history.bookings().contains(detail.booking().summary());
        check(history.success() && listedAsCancelled, "취소 내역이 목록에 남음");
        check(claimCount(original.request().holdId(), "CONFIRMED") == 0, "취소한 예매의 확정 점유가 해제됨");

        HistoryBooking replacement = bookForHistory(fixture.second(), showtime, seats);
        var retry = CLIENT.cancelBooking(owner, number);
        check(retry.success() && retry.booking().equals(detail.booking()), "재시도는 동일한 취소 상세를 반환함");
        check(claimCount(replacement.request().holdId(), "CONFIRMED") == 2, "이전 취소 재시도가 새 예매 좌석을 건드리지 않음");

        var recovery = CLIENT.findBookingAttempt(owner, original.request().requestId().toString());
        check(recovery.status() == BookingAttemptResult.Status.CONFIRMED
                && recovery.booking().equals(detail.booking()), "결제 요청 번호로 기존 취소 예매를 계속 찾을 수 있음");
        check(bookingCount(original.request()) == 1, "취소 재시도로 예매가 늘지 않음");
        System.out.println("PASS S09 취소 응답 유실, 취소 기록 보존, 좌석 재예매, 중복 취소");
    }

    // 좌석을 지우는 SQL이 실패하면 예매 상태 변경과 좌석 해제가 함께 되돌아가는지 확인함
    private static void checkCancellationRollback(Fixture fixture) throws SQLException {
        long showtime = addShowtime(fixture, "22:20:00");
        HistoryBooking original = bookForHistory(fixture.first(), showtime, List.of(fixture.a1(), fixture.a2()));
        long holdId = original.request().holdId();
        String number = original.detail().summary().bookingNumber();
        String owner = fixture.first().sessionToken();
        String trigger = "s09_cancel_fail_" + holdId;

        // 이번 검사에 해당하는 점유를 해제할 때만 SQL 오류를 발생시킴
        String createTrigger = """
                CREATE TRIGGER %s BEFORE DELETE ON seat_claims
                FOR EACH ROW
                BEGIN
                    IF OLD.hold_id = %d AND OLD.seat_id = %d THEN
                        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S09 test seat release failure';
                    END IF;
                END
                """.formatted(trigger, holdId, fixture.a2());
        executeUpdate(createTrigger);
        try {
            var failed = CLIENT.cancelBooking(owner, number);
            check(failed.errorCode() == BookingErrorCode.SERVER_ERROR, "좌석 해제 SQL 오류를 소켓으로 반환함");
            check(savedBookingStatus(number) == BookingStatus.ACTIVE
                    && claimCount(holdId, "CONFIRMED") == 2, "오류 뒤 예매 상태와 확정 좌석 두 개를 유지함");
        } finally {
            executeUpdate("DROP TRIGGER " + trigger);
        }

        // 점유 한 행을 미리 지운 테스트 데이터에서 남은 한 자리만 해제되는 것을 방지함
        String deleteClaim = """
                DELETE FROM seat_claims
                WHERE screening_id = ?
                  AND hold_id = ?
                  AND seat_id = ?
                """;
        executeUpdate(deleteClaim, showtime, holdId, fixture.a2());
        try {
            var incomplete = CLIENT.cancelBooking(owner, number);
            check(incomplete.errorCode() == BookingErrorCode.SERVER_ERROR, "해제 개수가 맞지 않으면 실패를 반환함");
            check(savedBookingStatus(number) == BookingStatus.ACTIVE
                    && claimCount(holdId, "CONFIRMED") == 1, "부분 해제에서도 상태 변경과 남은 좌석 삭제를 되돌림");
        } finally {
            // 검사를 위해 지웠던 확정 점유 한 행을 원래대로 복원함
            String restoreClaim = """
                    INSERT INTO seat_claims (screening_id, auditorium_id, seat_id, hold_id, claim_state)
                    VALUES (?, ?, ?, ?, 'CONFIRMED')
                    """;
            executeUpdate(restoreClaim, showtime, fixture.auditoriumId(), fixture.a2(), holdId);
        }
        System.out.println("PASS S09 좌석 해제 SQL 오류와 부분 해제 시 롤백");
    }

    // 현황에 확인할 예매를 실제 소켓으로 결제하고 확정 응답을 반환함
    private static HistoryBooking bookForHistory(LoginResult user, long showtime, List<Long> seats) {
        SeatHoldResult held = hold(user, showtime, seats);
        // 예매 내역과 종영 검사에는 심야 회차를 사용하므로 두 명의 10% 할인 금액을 사용함
        CreateBookingRequest request = booking(user, showtime, held.holdId(), seats,
                PaymentMethod.KAKAO_PAY, 21_600, UUID.randomUUID());
        var result = CLIENT.createBooking(request);
        check(result.success(), "심야 회차 검증 예매 확정, 오류 " + result.errorCode());
        return new HistoryBooking(request, result.booking());
    }

    // 취소 결과를 소켓 응답에 의존하지 않고 DB에서 확인함
    private static BookingStatus savedBookingStatus(String number) throws SQLException {
        String status = readValue("SELECT status FROM bookings WHERE booking_no = ?", String.class, number);
        return BookingStatus.valueOf(status);
    }

    // 응답을 읽지 않은 소켓을 닫기 전에 DB에 취소 상태가 반영되기를 기다림
    private static void waitForCancellation(String bookingNumber) throws SQLException, InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            boolean cancelled = savedBookingStatus(bookingNumber) == BookingStatus.CANCELLED;
            if (cancelled) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("예매 취소 상태가 DB에 반영되지 않았습니다.");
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
    private static Fixture createFixture(String stage) throws SQLException {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        // 기본 영화의 판매 기간이나 기존 테스트 데이터에 의존하지 않도록 전용 영화를 등록함
        String movieSql = """
                INSERT INTO movies (title, genre, rating, runtime_minutes, synopsis, release_date)
                VALUES (?, '드라마', '전체 관람가', 120, '', CURRENT_DATE - INTERVAL 1 DAY)
                """;
        long movieId = insert(movieSql, stage + "-" + suffix);
        // 반복 실행해도 이전 테스트와 좌석 점유가 겹치지 않는 상영관을 만듦
        long hall = insert("INSERT INTO auditoriums (name) VALUES (?)", stage + "-" + suffix);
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

    // 결제 도중 편성이 바뀌면 이전 번호의 신규 판매만 차단하고 취소 내역과 확보 해제를 유지하는지 확인함
    private static void checkReplacedShowtime(Fixture fixture) throws SQLException {
        var movies = new SocketMovieClient();
        var seats = List.of(fixture.a1(), fixture.a2());
        long oldId = addShowtime(fixture, "22:15:00");
        var ticket = bookForHistory(fixture.first(), oldId, seats);
        var original = ticket.detail().summary();
        String owner = fixture.first().sessionToken();
        check(CLIENT.cancelBooking(owner, original.bookingNumber()).success(), "편성 변경 전 예매 취소");

        // 다른 회원이 같은 좌석을 확보한 채 결제 화면을 보고 있는 상황을 준비함
        var buyer = fixture.second();
        var held = hold(buyer, oldId, seats);
        var quote = new QuoteRequest(oldId, AUDIENCE);
        int total = CLIENT.getQuote(quote).quote().totalAmount();
        var payment = booking(buyer, oldId, held.holdId(), seats, PaymentMethod.CARD, total, UUID.randomUUID());

        // 이 검사에서 만든 회차만 편성에서 제외하고 같은 관의 다른 시각에 새 회차를 추가함
        String archive = "UPDATE screenings SET removed_at = CURRENT_TIMESTAMP WHERE screening_id = ?";
        executeUpdate(archive, oldId);
        long newId = addShowtime(fixture, "23:15:00");
        LocalDate day = original.startsAt().toLocalDate();
        var shows = movies.listShowtimes(new ShowtimeQuery(fixture.movieId(), day, TimeBand.ALL));
        check(shows.success() && shows.showtimes().size() == 1
                && shows.showtimes().getFirst().showtimeId() == newId, "영화별 목록에 새 회차만 표시");
        var all = movies.listShowtimes(new ShowtimeQuery(null, day, TimeBand.ALL));
        check(all.success() && all.showtimes().stream().noneMatch(show -> show.showtimeId() == oldId),
                "빠른예매에서 이전 회차 제외");
        check(movies.getSeatMap(oldId).errorCode() == SeatMapErrorCode.SHOWTIME_NOT_FOUND, "이전 회차 좌석 조회 거절");
        check(CLIENT.getQuote(quote).errorCode() == QuoteErrorCode.SHOWTIME_NOT_FOUND, "이전 회차 금액 조회 거절");
        var retry = CLIENT.holdSeats(holdRequest(fixture.first(), oldId, seats));
        check(retry.errorCode() == SeatHoldErrorCode.SHOWTIME_NOT_FOUND, "이전 회차 신규 확보 거절");
        check(CLIENT.createBooking(payment).errorCode() == BookingErrorCode.SHOWTIME_NOT_FOUND, "이전 회차 결제 거절");
        check(bookingCount(payment) == 0, "편성 제외 후 신규 예매 미저장");

        // 이전 좌석 확보는 새 회차로 옮기지 않으며 기존 번호로 직접 해제할 수 있어야 함
        checkSeatMap(fixture, newId, SeatStatus.AVAILABLE);
        check(claimCount(held.holdId(), "HELD") == seats.size(), "이전 회차의 임시 확보 유지");
        var release = new ReleaseSeatHoldRequest(buyer.sessionToken(), held.holdId());
        check(CLIENT.releaseSeatHold(release).isEmpty(), "이전 회차의 임시 확보 해제");
        check(claimCount(held.holdId(), "HELD") == 0, "해제한 좌석 점유 제거");

        // 취소한 표의 목록·상세와 최초 결제 요청 재조회에는 원래 관과 시작 시각을 사용함
        var detail = CLIENT.getMyBooking(owner, original.bookingNumber());
        check(detail.success() && detail.booking().summary().status() == BookingStatus.CANCELLED, "취소 내역 보존");
        var cancelled = detail.booking().summary();
        check(cancelled.showtimeId() == oldId && cancelled.startsAt().equals(original.startsAt())
                && cancelled.auditoriumName().equals(original.auditoriumName()), "예매 당시 회차 정보 보존");
        check(CLIENT.listMyBookings(owner).bookings().contains(cancelled), "목록에 취소한 표 유지");
        var recovered = CLIENT.createBooking(ticket.request());
        check(recovered.success() && recovered.booking().summary().equals(cancelled), "재시도 시 원래 취소 내역 반환");
        check(bookingCount(ticket.request()) == 1, "기존 요청으로 중복 예매 방지");
        System.out.println("PASS S14 이전 회차 판매 차단, 기존 확보 해제와 예매 내역 보존");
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

    // 화면 대신 재조회 결과를 순서대로 받아 취소 후 실제 좌석이 다시 열리는지 검증함
    private static final class SeatUpdates implements SeatSubscription.View {
        private final LinkedBlockingQueue<SeatMapResult> results = new LinkedBlockingQueue<>();

        // 화면 스레드에서 받은 결과는 보관하고 검사 스레드에서만 대기함
        @Override
        public void receive(SeatSubscription source, SeatMapResult result) {
            results.add(result);
        }

        // 알림을 받은 즉시 재조회한 결과로 변경이 이미 DB에 반영됐는지 확인함
        void expect(SeatStatus expected) throws InterruptedException {
            var result = results.poll(8, TimeUnit.SECONDS);
            check(result != null && result.success(), "좌석 알림 재조회 " + expected);
            check(result.seats().getFirst().status() == expected, "A1 좌석 상태 " + expected);
        }
    }

    // 고객 한 명의 결제 전후 변화를 다른 연결에서 새로고침 없이 확인함
    private static void checkSeatPush(Fixture fixture) throws Exception {
        long showtime = addShowtime(fixture, "22:30:00");
        var seats = List.of(fixture.a1(), fixture.a2());
        var buyer = fixture.first();
        var updates = new SeatUpdates();
        try (var subscription = new SeatSubscription(showtime, new SocketMovieClient(), updates)) {
            subscription.start();
            updates.expect(SeatStatus.AVAILABLE);
            var first = hold(buyer, showtime, seats);
            updates.expect(SeatStatus.HELD);
            var release = new ReleaseSeatHoldRequest(buyer.sessionToken(), first.holdId());
            check(CLIENT.releaseSeatHold(release).isEmpty(), "임시 확보 해제");
            updates.expect(SeatStatus.AVAILABLE);

            var second = hold(buyer, showtime, seats);
            updates.expect(SeatStatus.HELD);
            var request = booking(buyer, showtime, second.holdId(), seats,
                    PaymentMethod.KAKAO_PAY, 21_600, UUID.randomUUID());
            var result = CLIENT.createBooking(request);
            check(result.success(), "좌석 알림 검증용 예매 확정");
            updates.expect(SeatStatus.CONFIRMED);
            String number = result.booking().summary().bookingNumber();
            check(CLIENT.cancelBooking(buyer.sessionToken(), number).success(), "예매 취소");
            updates.expect(SeatStatus.AVAILABLE);
        }
        System.out.println("PASS 좌석 구독, 확보·해제·확정·취소 후 자동 재조회");
    }

    // 짧은 확보를 두 번 만들어 일반 만료와 서버 재시작 후 복원된 만료를 각각 확인함
    private static void checkSeatExpiry() throws Exception {
        // 서버가 사용하는 MySQL 세션의 시간대를 검사 결과와 함께 기록함
        String dbZone = readValue("SELECT @@session.time_zone", String.class);
        System.out.println("JVM " + java.time.ZoneId.systemDefault() + " / MySQL " + dbZone);
        long showtime;
        Process first = startServer(5);
        try {
            waitForServer(first);
            var fixture = createFixture("Expiry");
            showtime = addShowtime(fixture, "19:00:00");
            var seats = List.of(fixture.a1(), fixture.a2());
            var updates = new SeatUpdates();
            try (var subscription = new SeatSubscription(showtime, new SocketMovieClient(), updates)) {
                subscription.start();
                updates.expect(SeatStatus.AVAILABLE);
                hold(fixture.first(), showtime, seats);
                updates.expect(SeatStatus.HELD);
                // 너무 이른 알림은 HELD를 다시 받고 늦거나 누락된 알림은 대기 제한으로 실패함
                updates.expect(SeatStatus.AVAILABLE);
                System.out.println("PASS 신규 확보의 DB 기준 자동 만료");
            }
            // 두 번째 확보가 남은 상태로 종료해 첫 서버의 대기작업에 의존하지 않도록 함
            hold(fixture.second(), showtime, seats);
        } finally {
            stopServer(first);
        }

        Process restarted = startServer(5);
        try {
            waitForServer(restarted);
            var updates = new SeatUpdates();
            try (var subscription = new SeatSubscription(showtime, new SocketMovieClient(), updates)) {
                subscription.start();
                updates.expect(SeatStatus.HELD);
                updates.expect(SeatStatus.AVAILABLE);
                System.out.println("PASS 재시작 후 복원된 확보의 DB 기준 자동 만료");
            }
        } finally {
            stopServer(restarted);
        }
    }

    // 실행 중인 서버를 건드리지 않도록 테스트 포트를 먼저 확인함
    private static void requireFreePort() throws IOException {
        try (var probe = new ServerSocket(); var pushProbe = new ServerSocket()) {
            probe.bind(SERVER);
            pushProbe.bind(new InetSocketAddress(SERVER.getAddress(), SeatPushProtocol.PORT));
        } catch (IOException error) {
            throw new IOException("5100·5101 포트를 비운 뒤 검사를 다시 실행해 주세요.", error);
        }
    }

    // 같은 클래스 경로와 테스트 DB 환경 변수로 기존 ServerMain을 실행함
    private static Process startServer(int holdSeconds) throws IOException {
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        String executable = windows ? "java.exe" : "java";
        String java = Path.of(System.getProperty("java.home"), "bin", executable).toString();
        var process = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), ServerMain.class.getName());
        process.environment().put("CINEMA_SEAT_HOLD_SECONDS", Integer.toString(holdSeconds));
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
