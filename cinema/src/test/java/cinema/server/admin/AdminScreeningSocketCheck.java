package cinema.server.admin;

import cinema.client.transport.AdminClient;
import cinema.client.transport.SocketAdminClient;
import cinema.client.transport.SocketAuthClient;
import cinema.client.transport.SocketBookingClient;
import cinema.client.transport.SocketMovieClient;
import cinema.dto.admin.AdminErrorCode;
import cinema.dto.admin.RegisterMovieRequest;
import cinema.dto.admin.ScreeningCard;
import cinema.dto.admin.ScreeningEdit;
import cinema.dto.admin.ScreeningEdit.Mode;
import cinema.dto.admin.ScreeningResult;
import cinema.dto.auth.LoginRequest;
import cinema.dto.auth.SignUpRequest;
import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.BookingErrorCode;
import cinema.dto.booking.CreateBookingRequest;
import cinema.dto.booking.PaymentMethod;
import cinema.dto.booking.QuoteRequest;
import cinema.dto.booking.ReleaseSeatHoldRequest;
import cinema.dto.booking.SeatHoldErrorCode;
import cinema.dto.booking.SeatHoldRequest;
import cinema.dto.movie.SeatMapErrorCode;
import cinema.dto.movie.ShowtimeQuery;
import cinema.dto.movie.TimeBand;
import cinema.server.db.DbConnection;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

// 별도 테스트 DB에 screening_schedule.sql까지 적용한 뒤 ServerMain을 실행하고 S13_EMAIL·S13_PASSWORD를 지정함
// 7일 뒤부터 이틀간 비어 있는 두 관을 사용하며 검사 후 테스트 회원·종영작·이전 회차·취소 내역은 보존함
// --db를 지정하면 서버와 같은 cinema_s7_test 연결 설정과 TRIGGER 권한으로 저장 실패 복구도 검사함
public final class AdminScreeningSocketCheck {
    private static final AdminClient ADMIN = new SocketAdminClient();
    private static final SocketAuthClient AUTH = new SocketAuthClient();
    private static final SocketMovieClient MOVIES = new SocketMovieClient();
    private static final SocketBookingClient BOOKINGS = new SocketBookingClient();
    private static final AudienceCounts ONE = new AudienceCounts(1, 0, 0, 0);

    // 두 관리자 세션과 고객 세션을 나누고 이번 검사에서 만든 영화 번호만 변경함
    private record Fixture(String admin, String other, String customer, LocalDate day,
                           long hall, long secondHall, long movie, long secondMovie) {}

    // 관리자 계정으로 두 번 로그인해 서로 다른 소켓 요청이 같은 관을 편성할 때의 결과를 확인함
    public static void main(String[] args) throws Exception {
        String email = System.getenv("S13_EMAIL");
        String password = System.getenv("S13_PASSWORD");
        boolean missingEmail = email == null || email.isBlank();
        boolean missingPassword = password == null || password.isBlank();
        check(!missingEmail && !missingPassword, "테스트 관리자 S13_EMAIL과 S13_PASSWORD를 설정하세요.");
        var login = new LoginRequest(email, password);
        String admin = loginAdmin(login);
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
        try {
            run(admin, login, today, List.of(args).contains("--db"));
        } finally {
            AUTH.logout(admin);
        }
        expect(ADMIN.listScreenings(admin, today), AdminErrorCode.SESSION_EXPIRED);
        System.out.println("PASS S14 상영 편성");
    }

    // 본인 확인을 거친 관리자 세션과 일반 회원 세션으로 같은 네 명령을 검사함
    private static void run(String admin, LoginRequest login, LocalDate today, boolean databaseChecks)
            throws Exception {
        LocalDate day = today.plusDays(7);
        var schedule = ADMIN.listScreenings(admin, day);
        check(schedule.success() && schedule.halls().size() >= 2, "테스트 상영관 두 곳 필요");
        long hall = schedule.halls().getFirst().id();
        long secondHall = schedule.halls().get(1).id();
        String other = loginAdmin(login);
        String customer = loginCustomer();
        try {
            long movie = register(admin, "편성 검사", today, day.plusDays(1));
            long secondMovie = register(admin, "동시 편성 검사", day, day);
            var fixture = new Fixture(admin, other, customer, day, hall, secondHall, movie, secondMovie);
            checkMidnight(fixture);
            checkConcurrentSchedules(fixture);
            checkBooking(fixture);
            checkConcurrentPayment(fixture, null, Order.ANY);
            if (databaseChecks) {
                checkDatabase(fixture);
            }
            check(ADMIN.retireMovie(admin, movie).success(), "검사 영화 종영");
            check(ADMIN.retireMovie(admin, secondMovie).success(), "동시 편성 영화 종영");
            expect(ADMIN.createScreening(admin, movie, form(hall, day, 10)), AdminErrorCode.OUT_OF_PERIOD);
        } finally {
            AUTH.logout(customer);
            AUTH.logout(other);
        }
    }

    // 관리자 로그인 실패와 편성 실패를 구분함
    private static String loginAdmin(LoginRequest request) {
        var login = AUTH.loginAdmin(request);
        check(login.success(), "관리자 로그인 " + login.errorCode());
        return login.sessionToken();
    }

    // 기존 회원의 권한이나 예매에 영향을 주지 않도록 새 고객을 생성함
    private static String loginCustomer() {
        String email = UUID.randomUUID() + "@example.test";
        String password = UUID.randomUUID().toString();
        check(AUTH.signUp(new SignUpRequest(email, password, "편성 검사")).success(), "고객 가입");
        var login = AUTH.login(new LoginRequest(email, password));
        check(login.success(), "고객 로그인");
        return login.sessionToken();
    }

    // 120분짜리 영화 두 편으로 자정과 편성 중복 경계를 일정하게 유지함
    private static long register(String token, String title, LocalDate release, LocalDate end) {
        var result = ADMIN.registerMovie(token,
                new RegisterMovieRequest(title, "드라마", "전체 관람가", 120, release, end, ""));
        check(result.success(), "검사 영화 등록 " + result.errorCode());
        return result.movieId();
    }

    // 자정이 지나도 시작일에만 표시되는지, 충돌한 상대 회차가 정확히 전달되는지 확인함
    private static void checkMidnight(Fixture f) {
        String token = f.admin();
        LocalDate day = f.day();
        LocalDate next = day.plusDays(1);
        expect(ADMIN.createScreening(token, f.secondMovie(), form(f.hall(), day.minusDays(1), 10)), AdminErrorCode.OUT_OF_PERIOD);
        expect(ADMIN.createScreening(token, f.secondMovie(), form(f.hall(), next, 10)), AdminErrorCode.OUT_OF_PERIOD);
        expect(ADMIN.createScreening(token, f.movie(), form(f.hall(), day.minusDays(8), 10)), AdminErrorCode.ALREADY_STARTED);

        // 개봉일과 종영일이 같은 영화도 그날 밤에 시작하면 다음 날까지 상영할 수 있어야 함
        var late = form(f.hall(), day, 23);
        long first = saved(ADMIN.createScreening(token, f.secondMovie(), late));
        var card = find(f, first);
        check(card.overnight() && card.end().equals(next.atTime(1, 0)), "종영일 심야 회차의 익일 종료");
        check(card.editable() && card.start().equals(late.start()), "미래 회차의 시작 시각과 편집 상태");
        var clash = ADMIN.createScreening(token, f.movie(), new ScreeningEdit(f.hall(), next.atTime(0, 30), Mode.FORM));
        expect(clash, AdminErrorCode.TIME_CONFLICT);
        check(clash.cards().equals(List.of(card)), "충돌 회차의 영화·관·시각 전달");
        long adjacent = saved(ADMIN.createScreening(token, f.movie(), form(f.hall(), next, 1)));
        var tomorrow = ADMIN.listScreenings(token, next);
        check(tomorrow.success() && tomorrow.cards().stream().noneMatch(row -> row.screeningId() == first),
                "전날 심야 회차를 다음 날 목록에 중복 표시하지 않음");
        long other = saved(ADMIN.createScreening(token, f.movie(), form(f.secondHall(), day, 23)));
        remove(token, other);
        remove(token, adjacent);

        // 고객에게는 같은 번호의 조회·등록·수정·삭제를 모두 거절해야 함
        expect(ADMIN.listScreenings(f.customer(), day), AdminErrorCode.ACCESS_DENIED);
        expect(ADMIN.createScreening(f.customer(), f.movie(), late), AdminErrorCode.ACCESS_DENIED);
        expect(ADMIN.updateScreening(f.customer(), first, late), AdminErrorCode.ACCESS_DENIED);
        expect(ADMIN.deleteScreening(f.customer(), first), AdminErrorCode.ACCESS_DENIED);
        check(saved(ADMIN.updateScreening(token, first, late)) == first, "제자리 저장 시 번호 유지");
        for (Mode mode : List.of(Mode.MOVIE_DRAG, Mode.HALL_DRAG)) {
            expect(ADMIN.updateScreening(token, first, new ScreeningEdit(f.hall(), next.atTime(10, 0), mode)),
                    AdminErrorCode.INVALID_MOVE);
        }
        expect(ADMIN.updateScreening(token, first, new ScreeningEdit(f.secondHall(), day.atTime(22, 0),
                Mode.MOVIE_DRAG)), AdminErrorCode.INVALID_MOVE);
        long shifted = saved(ADMIN.updateScreening(token, first,
                new ScreeningEdit(f.hall(), day.atTime(22, 0), Mode.MOVIE_DRAG)));
        check(shifted != first, "영화별 드래그 후 새 번호");
        expect(ADMIN.updateScreening(f.other(), first, late), AdminErrorCode.SCREENING_NOT_FOUND);
        long moved = saved(ADMIN.updateScreening(token, shifted,
                new ScreeningEdit(f.secondHall(), day.atTime(22, 0), Mode.HALL_DRAG)));
        check(moved != shifted && find(f, moved).hallId() == f.secondHall(), "상영관별 드래그로 관 변경");
        long again = saved(ADMIN.createScreening(token, f.secondMovie(), late));
        remove(token, again);
        remove(token, moved);
        expect(ADMIN.deleteScreening(token, moved), AdminErrorCode.SCREENING_NOT_FOUND);
        System.out.println("PASS 관리자 권한, 상영 기간, 심야 충돌, 드래그와 재편성");
    }

    // 다른 영화 두 편을 동시에 신청해 영화 잠금과 별개로 같은 관의 중복 편성이 차단되는지 검사함
    private static void checkConcurrentSchedules(Fixture f) throws Exception {
        var start = new CyclicBarrier(2);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return ADMIN.createScreening(f.admin(), f.movie(), form(f.hall(), f.day(), 19));
            });
            var second = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                var edit = new ScreeningEdit(f.hall(), f.day().atTime(19, 30), Mode.FORM);
                return ADMIN.createScreening(f.other(), f.secondMovie(), edit);
            });
            var left = first.get(10, TimeUnit.SECONDS);
            var right = second.get(10, TimeUnit.SECONDS);
            check(left.success() != right.success(), "동시에 신청한 두 영화 중 한 편만 저장");
            long id = saved(left.success() ? left : right);
            var rejected = left.success() ? right : left;
            expect(rejected, AdminErrorCode.TIME_CONFLICT);
            check(rejected.cards().equals(List.of(find(f, id))), "충돌 응답과 실제 저장된 회차 일치");
            remove(f.admin(), id);
        }
        System.out.println("PASS 두 관리자 세션의 동시 편성");
    }

    // 임시 확보만 있는 회차를 옮긴 뒤 실제 결제와 취소에 따라 편집 가능 여부가 바뀌는지 확인함
    private static void checkBooking(Fixture f) {
        long old = saved(ADMIN.createScreening(f.admin(), f.movie(), form(f.hall(), f.day(), 12)));
        var pending = preparePayment(f, old);
        var target = form(f.secondHall(), f.day(), 13);
        long current = saved(ADMIN.updateScreening(f.admin(), old, target));
        check(current != old, "확보 중 편성 변경");
        var shows = MOVIES.listShowtimes(new ShowtimeQuery(f.movie(), f.day(), TimeBand.ALL));
        check(shows.success() && shows.showtimes().size() == 1, "고객 목록에 한 회차만 표시");
        check(shows.showtimes().getFirst().showtimeId() == current, "최신 회차 번호로 조회");
        check(MOVIES.getSeatMap(old).errorCode() == SeatMapErrorCode.SHOWTIME_NOT_FOUND, "이전 좌석 조회 차단");
        var retry = new SeatHoldRequest(f.customer(), UUID.randomUUID(), old, ONE, pending.seatIds());
        check(BOOKINGS.holdSeats(retry).errorCode() == SeatHoldErrorCode.SHOWTIME_NOT_FOUND, "이전 번호 확보 거절");
        check(BOOKINGS.createBooking(pending).errorCode() == BookingErrorCode.SHOWTIME_NOT_FOUND, "이전 번호 결제 거절");
        release(pending);

        var paid = BOOKINGS.createBooking(preparePayment(f, current));
        check(paid.success(), "현재 회차 결제 " + paid.errorCode());
        var original = paid.booking().summary();
        var card = find(f, current);
        check(card.booked() && !card.editable(), "확정 예매가 있는 회차 카드");
        var change = form(f.hall(), f.day(), 14);
        expect(ADMIN.updateScreening(f.admin(), current, change), AdminErrorCode.ACTIVE_BOOKINGS);
        expect(ADMIN.updateScreening(f.admin(), current,
                new ScreeningEdit(f.hall(), change.start(), Mode.HALL_DRAG)), AdminErrorCode.ACTIVE_BOOKINGS);
        expect(ADMIN.deleteScreening(f.admin(), current), AdminErrorCode.ACTIVE_BOOKINGS);
        check(find(f, current).equals(card), "거절 후 원본 유지");

        check(BOOKINGS.cancelBooking(f.customer(), original.bookingNumber()).success(), "확정 예매 취소");
        long moved = saved(ADMIN.updateScreening(f.admin(), current, change));
        var history = BOOKINGS.getMyBooking(f.customer(), original.bookingNumber());
        check(history.success(), "이동 후 취소 내역 조회");
        var cancelled = history.booking().summary();
        check(cancelled.showtimeId() == current && cancelled.startsAt().equals(original.startsAt())
                && cancelled.auditoriumName().equals(original.auditoriumName()), "취소 표의 번호·시각·관 보존");
        remove(f.admin(), moved);
        System.out.println("PASS 임시 확보 중 이동, 확정 표 보호와 취소 후 이동");
    }

    // 일반 실행에서는 두 요청의 순서를 제한하지 않고 DB 검사에서는 양쪽 결과를 각각 재현함
    private enum Order {
        ANY,           // 서버에 먼저 도착한 작업부터 처리함
        PAYMENT_FIRST, // 영화 행을 잠가 편성 변경만 대기시킴
        MOVE_FIRST     // 고객 행을 잠가 결제만 대기시킴
    }

    // 실제 결제와 편성 변경을 동시에 요청해 먼저 확정된 쪽만 성공하는지 확인함
    private static void checkConcurrentPayment(Fixture f, Connection gate, Order order) throws Exception {
        long old = saved(ADMIN.createScreening(f.admin(), f.movie(), form(f.hall(), f.day(), 15)));
        var payment = preparePayment(f, old);
        var start = new CyclicBarrier(2);
        try (var workers = Executors.newFixedThreadPool(2)) {
            boolean ordered = order != Order.ANY;
            if (ordered) {
                lockWaitingRequest(gate, f.movie(), payment.holdId(), order);
            }
            var booking = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return BOOKINGS.createBooking(payment);
            });
            var edit = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return ADMIN.updateScreening(f.admin(), old, form(f.secondHall(), f.day(), 16));
            });
            if (ordered) {
                // 먼저 진행할 요청이 끝나면 잠금을 풀어 상대 요청이 최신 상태를 확인하도록 함
                try {
                    var first = order == Order.PAYMENT_FIRST ? booking : edit;
                    first.get(4, TimeUnit.SECONDS);
                } finally {
                    gate.rollback();
                    gate.setAutoCommit(true);
                }
            }
            var paid = booking.get(10, TimeUnit.SECONDS);
            var moved = edit.get(10, TimeUnit.SECONDS);
            boolean paymentFirst = paid.success();
            boolean expectedOrder = !ordered || paymentFirst == (order == Order.PAYMENT_FIRST);
            check(expectedOrder, "결제와 편성 처리 순서 " + order);
            if (paymentFirst) {
                expect(moved, AdminErrorCode.ACTIVE_BOOKINGS);
                var ticket = paid.booking().summary();
                check(ticket.showtimeId() == old && find(f, old).booked(), "결제 우선 시 원본 유지");
                check(BOOKINGS.cancelBooking(f.customer(), ticket.bookingNumber()).success(), "경합 검사 예매 취소");
                remove(f.admin(), old);
            } else {
                check(paid.errorCode() == BookingErrorCode.SHOWTIME_NOT_FOUND, "편성 우선 시 이전 번호 결제 거절");
                long current = saved(moved);
                check(current != old && !find(f, current).booked(), "편성 우선 시 예매 없는 새 회차");
                release(payment);
                remove(f.admin(), current);
            }
            System.out.println("PASS 결제와 편성 변경 동시 요청 " + order + " · " + (paymentFirst ? "결제 우선" : "편성 우선"));
        }
    }

    // 임의로 시간을 지연하지 않고 한쪽 요청만 사용하는 행을 테스트 연결에서 먼저 잠금 처리함
    private static void lockWaitingRequest(Connection gate, long movie, long hold, Order order) throws SQLException {
        gate.setAutoCommit(false);
        boolean paymentFirst = order == Order.PAYMENT_FIRST;
        // 편성 변경은 영화 행을, 결제는 좌석을 확보한 고객 행을 먼저 잠금 처리함
        String sql = paymentFirst ? "SELECT id FROM movies WHERE id = ? FOR UPDATE" : """
                SELECT id
                FROM members
                WHERE id = (SELECT member_id FROM seat_holds WHERE hold_id = ?)
                FOR UPDATE
                """;
        try (var statement = gate.prepareStatement(sql)) {
            statement.setLong(1, paymentFirst ? movie : hold);
            try (var rows = statement.executeQuery()) {
                check(rows.next(), "동시 요청 검사 대상 잠금 " + order);
            }
        }
    }

    // 서버가 계산한 금액과 실제 확보한 좌석 번호로 한 명의 결제 요청을 준비함
    private static CreateBookingRequest preparePayment(Fixture f, long id) {
        var map = MOVIES.getSeatMap(id);
        check(map.success(), "검사 회차 좌석 조회");
        var seats = List.of(map.seats().getFirst().seatId());
        var quote = BOOKINGS.getQuote(new QuoteRequest(id, ONE));
        check(quote.success(), "예매 금액 확인");
        var hold = BOOKINGS.holdSeats(new SeatHoldRequest(f.customer(), UUID.randomUUID(), id, ONE, seats));
        check(hold.success(), "좌석 확보 " + hold.errorCode());
        return new CreateBookingRequest(f.customer(), hold.holdId(), id, ONE, seats,
                PaymentMethod.CARD, quote.quote().totalAmount(), UUID.randomUUID());
    }

    // 이동 전 회차의 좌석도 확보했던 고객이 직접 해제할 수 있는지 확인함
    private static void release(CreateBookingRequest request) {
        var release = new ReleaseSeatHoldRequest(request.sessionToken(), request.holdId());
        check(BOOKINGS.releaseSeatHold(release).isEmpty(), "이전 회차 좌석 확보 해제");
    }

    // 별도 테스트 DB에서 이번 영화의 새 회차 등록만 실패시켜 원본이 복구되는지 검사함
    private static void checkDatabase(Fixture f) throws Exception {
        try (var connection = DbConnection.open()) {
            check("cinema_s7_test".equals(connection.getCatalog()), "DB 검사는 cinema_s7_test에서만 실행 가능");
            checkConcurrentPayment(f, connection, Order.PAYMENT_FIRST);
            checkConcurrentPayment(f, connection, Order.MOVE_FIRST);
            long id = saved(ADMIN.createScreening(f.admin(), f.movie(), form(f.hall(), f.day(), 10)));
            var original = find(f, id);
            String trigger = "s14_fail_insert_" + id;
            // 해당 영화에만 오류를 발생시켜 다른 회차의 저장을 방해하지 않도록 제한함
            String create = """
                    CREATE TRIGGER %s BEFORE INSERT ON screenings
                    FOR EACH ROW
                    BEGIN
                        IF NEW.movie_id = %d THEN
                            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S14 insert failure';
                        END IF;
                    END
                    """.formatted(trigger, f.movie());
            try (var statement = connection.createStatement()) {
                statement.executeUpdate(create);
                try {
                    var result = ADMIN.updateScreening(f.admin(), id, form(f.hall(), f.day(), 11));
                    expect(result, AdminErrorCode.SERVER_ERROR);
                    check(original.equals(find(f, id)), "새 회차 등록 실패 시 원본으로 복구");
                } finally {
                    // 이 검사에서 만든 실패 조건만 해제함
                    statement.executeUpdate("DROP TRIGGER " + trigger);
                }
            }
            remove(f.admin(), id);
            checkStarted(connection, f);
            checkRevokedRole(connection, f);
        }
        System.out.println("PASS 변경 실패 시 원본 복구, 시작한 회차 보호와 관리자 권한 회수");
    }

    // 현재 편성보다 앞선 시각을 사용해 기존 회차와 겹치지 않는 과거 회차를 준비함
    private static void checkStarted(Connection connection, Fixture f) throws SQLException {
        // 120분짜리 테스트 영화가 이 관의 첫 회차 시작 전에 끝나도록 배치함
        String sql = """
                INSERT INTO screenings (movie_id, auditorium_id, starts_at)
                SELECT ?, ?, LEAST(CURRENT_DATE, COALESCE(MIN(starts_at), CURRENT_DATE)) - INTERVAL 2 HOUR
                FROM screenings
                WHERE auditorium_id = ?
                  AND removed_at IS NULL
                """;
        long id;
        try (var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, f.movie());
            statement.setLong(2, f.hall());
            statement.setLong(3, f.hall());
            statement.executeUpdate();
            try (var keys = statement.getGeneratedKeys()) {
                check(keys.next(), "시작한 회차 번호 확인");
                id = keys.getLong(1);
            }
        }
        try {
            var card = new AdminScreeningDao().find(connection, id);
            var result = ADMIN.listScreenings(f.admin(), card.start().toLocalDate());
            check(card.started() && result.cards().contains(card), "이미 시작한 회차 표시");
            expect(ADMIN.updateScreening(f.admin(), id, form(f.hall(), f.day(), 17)), AdminErrorCode.ALREADY_STARTED);
            expect(ADMIN.deleteScreening(f.admin(), id), AdminErrorCode.ALREADY_STARTED);
        } finally {
            // 시작한 회차는 관리자 화면에서 지울 수 없어 이번에 생성한 테스트 회차만 편성에서 제외함
            String archive = """
                    UPDATE screenings
                    SET removed_at = CURRENT_TIMESTAMP
                    WHERE screening_id = ?
                      AND movie_id = ?
                    """;
            try (var statement = connection.prepareStatement(archive)) {
                statement.setLong(1, id);
                statement.setLong(2, f.movie());
                check(statement.executeUpdate() == 1, "과거 회차 검사 정리");
            }
        }
    }

    // 기존 관리자 대신 이번 검사에서 만든 계정의 권한만 변경해 세션 발급 후 재검사를 확인함
    private static void checkRevokedRole(Connection connection, Fixture f) throws SQLException {
        String email = UUID.randomUUID() + "@example.test";
        String password = UUID.randomUUID().toString();
        var member = AUTH.signUp(new SignUpRequest(email, password, "권한 회수 검사"));
        check(member.success(), "권한 검사 계정 가입");
        // 번호와 임의 생성한 이메일이 모두 일치하는 테스트 회원만 대상으로 지정함
        String sql = """
                UPDATE members
                SET member_role = ?
                WHERE id = ?
                  AND email = ?
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(2, member.memberId());
            statement.setString(3, email);
            statement.setString(1, "ADMIN");
            check(statement.executeUpdate() == 1, "검사 회원 관리자 지정");
            String token;
            try {
                token = loginAdmin(new LoginRequest(email, password));
            } finally {
                statement.setString(1, "CUSTOMER");
                check(statement.executeUpdate() == 1, "검사 회원 관리자 권한 회수");
            }
            try {
                expect(ADMIN.listScreenings(token, f.day()), AdminErrorCode.ACCESS_DENIED);
                expect(ADMIN.createScreening(token, f.movie(), form(f.hall(), f.day(), 9)), AdminErrorCode.ACCESS_DENIED);
            } finally {
                AUTH.logout(token);
            }
        }
    }

    // 입력 양식에서 지정한 관과 정각을 편성 요청으로 구성함
    private static ScreeningEdit form(long hall, LocalDate date, int hour) {
        return new ScreeningEdit(hall, date.atTime(hour, 0), Mode.FORM);
    }

    // 저장 결과에 양수 회차 번호가 포함됐는지 확인함
    private static long saved(ScreeningResult result) {
        check(result.success() && result.screeningId() > 0, "회차 저장 " + result.errorCode());
        return result.screeningId();
    }

    // 이번 실행에서 생성한 번호만 지정해 편성에서 제외함
    private static void remove(String token, long id) {
        check(saved(ADMIN.deleteScreening(token, id)) == id, "제외한 회차 번호 " + id);
    }

    // 응답과 실제 시간표의 카드 정보가 일치하는지 비교할 수 있도록 번호로 조회함
    private static ScreeningCard find(Fixture f, long id) {
        var result = ADMIN.listScreenings(f.admin(), f.day());
        check(result.success(), "관리자 편성 조회 " + result.errorCode());
        for (var card : result.cards()) {
            boolean matched = card.screeningId() == id;
            if (matched) {
                return card;
            }
        }
        throw new AssertionError("시간표에 없는 회차 번호 " + id);
    }

    // 예상한 오류 코드와 서버의 실제 응답을 함께 확인함
    private static void expect(ScreeningResult result, AdminErrorCode expected) {
        check(expected == result.errorCode(), "기대 " + expected + ", 실제 " + result.errorCode());
    }

    // 처음 실패한 검사의 원인을 알 수 있도록 설명과 함께 중단함
    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
