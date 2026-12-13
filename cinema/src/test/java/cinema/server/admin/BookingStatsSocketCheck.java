package cinema.server.admin;

import cinema.client.transport.AdminClient;
import cinema.client.transport.SocketAdminClient;
import cinema.client.transport.SocketAuthClient;
import cinema.dto.admin.AdminErrorCode;
import cinema.dto.admin.BookingStatsResult;
import cinema.dto.admin.BookingStatsResult.Counts;
import cinema.dto.auth.LoginRequest;
import cinema.server.db.DbConnection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;

// 같은 계정의 일반·관리자 세션 구분과 영화별 통계, 로그아웃 후 접근 거절을 검사함
// --db를 지정하면 서버와 같은 테스트 DB에서 예매 원본을 읽어 건수와 인원을 따로 대조함
public final class BookingStatsSocketCheck {
    // 기존 관리자 계정으로 통계를 조회하고 검사 도중 실패해도 로그인 세션을 정리함
    public static void main(String[] args) throws SQLException {
        var auth = new SocketAuthClient();
        AdminClient api = new SocketAdminClient();
        var request = new LoginRequest(required("S13_EMAIL"), required("S13_PASSWORD"));
        var login = auth.loginAdmin(request);
        check(login.success(), "관리자 로그인 " + login.errorCode());
        String token = login.sessionToken();
        try {
            checkCustomerSession(auth, api, request);
            var result = api.getBookingStats(token);
            check(result.success(), "통계 조회 " + result.errorCode());
            checkMovies(result);

            boolean compareBookings = List.of(args).contains("--db");
            if (compareBookings) {
                checkBookings(result.total());
            }
        } finally {
            auth.logout(token);
        }

        var rejected = api.getBookingStats(token);
        check(rejected.errorCode() == AdminErrorCode.SESSION_EXPIRED, "로그아웃 후 통계 조회 차단");
        check(rejected.movies().isEmpty(), "로그아웃 후 영화별 통계 미전송");
        System.out.println("PASS S16");
    }

    // 관리자 세션이 살아 있어도 같은 계정의 일반 로그인 토큰은 모든 관리자 조회에서 거절되어야 함
    private static void checkCustomerSession(SocketAuthClient auth, AdminClient api, LoginRequest request) {
        var customer = auth.login(request);
        check(customer.success(), "관리자 계정의 일반 로그인 " + customer.errorCode());
        String token = customer.sessionToken();
        try {
            var stats = api.getBookingStats(token);
            check(stats.errorCode() == AdminErrorCode.ACCESS_DENIED, "일반 로그인 토큰의 통계 조회 차단");
            check(stats.movies().isEmpty(), "일반 로그인 토큰에 통계 미전송");
            check(api.listMovies(token).errorCode() == AdminErrorCode.ACCESS_DENIED, "영화 관리 차단");
            var schedule = api.listScreenings(token, LocalDate.now());
            check(schedule.errorCode() == AdminErrorCode.ACCESS_DENIED, "상영 편성 조회 차단");
            var status = api.getScreeningBookingStatus(token, 1L);
            check(status.errorCode() == AdminErrorCode.ACCESS_DENIED, "회차 현황 조회 차단");
        } finally {
            auth.logout(token);
        }
    }

    // 같은 제목의 영화도 번호로 구분하고 영화별 표에서 직접 더한 값과 전체 합계를 대조함
    private static void checkMovies(BookingStatsResult result) {
        var movieIds = new HashSet<Long>();
        long previousAudience = Long.MAX_VALUE;
        long previousId = 0;
        long audience = 0;
        long bookings = 0;
        long people = 0;
        long cancellations = 0;
        for (var movie : result.movies()) {
            Counts counts = movie.counts();
            check(movieIds.add(movie.movieId()), "영화 번호 중복 " + movie.movieId());
            boolean descending = counts.audience() < previousAudience;
            boolean orderedTie = counts.audience() == previousAudience && movie.movieId() > previousId;
            check(descending || orderedTie, "누적 관객 또는 동률 영화 번호 정렬 " + movie.movieId());
            check(counts.audience() <= counts.activePeople(), "누적 관객이 확정 인원을 초과함 " + movie.movieId());
            check(counts.activeBookings() <= counts.activePeople(), "확정 건수가 확정 인원을 초과함 " + movie.movieId());
            previousAudience = counts.audience();
            previousId = movie.movieId();
            audience += counts.audience();
            bookings += counts.activeBookings();
            people += counts.activePeople();
            cancellations += counts.cancellations();
            System.out.println(movie.movieId() + " " + movie.title() + " " + counts);
        }

        // 영화가 없을 때도 네 합계가 모두 0인지 확인함
        var expected = new Counts(audience, bookings, people, cancellations);
        check(expected.equals(result.total()), "영화별 합계와 전체 통계 불일치");
        System.out.println("전체 " + result.total());
    }

    // 좌석을 연결하면서 예매가 중복 집계되면 영화별 합계만으로는 발견할 수 없어 원본으로 확인함
    private static void checkBookings(Counts total) throws SQLException {
        // 예매 한 행을 한 건으로 세고 확정된 예매에서만 네 유형의 인원을 합산함
        String sql = """
                SELECT COUNT(CASE WHEN status = 'ACTIVE' THEN 1 END) AS active_count,
                       COALESCE(SUM(CASE WHEN status = 'ACTIVE'
                           THEN general_count + youth_count + senior_count + preferential_count
                           ELSE 0 END), 0) AS active_people,
                       COUNT(CASE WHEN status = 'CANCELLED' THEN 1 END) AS cancelled_count
                FROM bookings
                """;
        try (var connection = DbConnection.open();
             var statement = connection.prepareStatement(sql);
             var rows = statement.executeQuery()) {
            check(rows.next(), "예매 원본 합계 조회");
            check(rows.getLong("active_count") == total.activeBookings(), "원본 확정 건수 불일치");
            check(rows.getLong("active_people") == total.activePeople(), "원본 확정 인원 불일치");
            check(rows.getLong("cancelled_count") == total.cancellations(), "원본 취소 건수 불일치");
            System.out.println("예매 원본과 확정 건수·인원, 취소 건수 일치");
        }
    }

    // 계정 설정이 누락되면 실제 값 대신 환경 변수 이름만 안내함
    private static String required(String name) {
        String value = System.getenv(name);
        boolean missing = value == null || value.isBlank();
        if (missing) {
            throw new IllegalStateException(name + " 환경 변수를 설정하세요.");
        }
        return value;
    }

    // 예상 결과와 다른 첫 항목에서 검사를 중단함
    private static void check(boolean passed, String message) {
        if (!passed) {
            throw new AssertionError(message);
        }
    }
}
