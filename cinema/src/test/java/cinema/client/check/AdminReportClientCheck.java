package cinema.client.check;

import cinema.client.transport.AdminClient;
import cinema.client.transport.MockAdminClient;
import cinema.client.transport.SocketAdminClient;
import cinema.dto.admin.BookingStatsResult;
import cinema.dto.admin.BookingStatsResult.Counts;
import cinema.dto.booking.AudienceCounts;
import cinema.dto.movie.SeatStatus;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

// 서버 없이 관리자 영화 선택부터 회차별 현황과 전체 통계까지 호출 규격을 확인함
public final class AdminReportClientCheck {
    // 화면에서 사용할 인터페이스로만 조회하고 오류와 빈 결과를 구분함
    public static void main(String[] args) {
        AdminClient api = new MockAdminClient();
        String token = MockAdminClient.ADMIN_TOKEN;
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
        checkScreenings(api, token, today);
        checkStats(api, token);
        checkFailures(api, token);
        System.out.println("PASS S15 회차별 예매 현황 · S16 전체 및 영화별 통계");
    }

    // 같은 영화·시각의 서로 다른 관이 각자의 좌석도와 잔여석을 반환하는지 확인함
    private static void checkScreenings(AdminClient api, String token, LocalDate today) {
        var movies = api.listMovies(token);
        var day = api.listScreenings(token, today);
        check(movies.success() && day.success(), "영화와 시간표 조회");
        check(day.cards().size() == 2, "동시 상영 회차 두 건");
        var first = day.cards().get(0);
        var second = day.cards().get(1);
        check(first.movieId() == movies.movies().get(0).movieId(), "영화 선택과 회차 연결");
        check(first.movieId() == second.movieId() && first.start().equals(second.start()), "동일 영화·시각");
        check(first.hallId() != second.hallId() && first.screeningId() != second.screeningId(), "관과 회차 구분");

        var one = api.getScreeningBookingStatus(token, first.screeningId()).status();
        var two = api.getScreeningBookingStatus(token, second.screeningId()).status();
        check(one.confirmed().equals(new AudienceCounts(2, 1, 0, 0)), "유형별 인원");
        check(one.totalSeats() == 48 && one.remaining() == 43, "확정 3석과 임시 확보 2석 제외");
        check(one.seats().get(0).seatName().equals("A1") && one.seats().get(47).seatName().equals("F8"), "좌석 배치");
        check(one.seats().get(0).status() == SeatStatus.CONFIRMED, "A1 확정");
        check(one.seats().get(3).status() == SeatStatus.HELD, "A4 임시 확보");
        check(one.seats().get(5).available(), "A6 선택 가능");
        check(two.confirmed().total() == 0 && two.remaining() == 48, "빈 회차");
        var night = api.listScreenings(token, today.minusDays(1)).cards().get(0);
        check(night.overnight() && night.started(), "심야 종료 회차");
        var empty = api.listScreenings(token, today.plusDays(1));
        check(empty.success() && empty.cards().isEmpty(), "편성이 없는 날짜");
    }

    // 종료된 회차의 누적 관객과 예정 회차를 포함한 확정 인원을 따로 확인함
    private static void checkStats(AdminClient api, String token) {
        var stats = api.getBookingStats(token);
        check(stats.success() && stats.movies().size() == 3, "종영작과 예매 없는 작품 포함");
        check(stats.movies().get(0).counts().audience() == 2, "누적 관객 내림차순");
        check(stats.movies().get(1).counts().equals(new Counts(0, 1, 3, 0)), "예정 회차 인원");
        check(stats.total().equals(new Counts(2, 2, 5, 1)), "전체 합계");
        var empty = new BookingStatsResult(null, List.of());
        check(empty.success() && empty.total().equals(new Counts(0, 0, 0, 0)), "등록 영화 없음");
    }

    // 오류가 빈 좌석이나 실적 0건으로 표시되지 않도록 실패 응답을 확인함
    private static void checkFailures(AdminClient api, String token) {
        check("INVALID_INPUT".equals(api.getScreeningBookingStatus(token, 0).errorCode()), "잘못된 회차 번호");
        var missing = api.getScreeningBookingStatus(token, 999);
        check("SCREENING_NOT_FOUND".equals(missing.errorCode()) && missing.status() == null, "없는 회차");
        check("SESSION_EXPIRED".equals(api.getBookingStats("").errorCode()), "세션 만료");
        check("ACCESS_DENIED".equals(api.getScreeningBookingStatus("customer", 101).errorCode()), "권한 거절");
        AdminClient socket = new SocketAdminClient();
        check("NOT_IMPLEMENTED".equals(socket.getScreeningBookingStatus(token, 101).errorCode()), "현황 연결 준비 중");
        check("NOT_IMPLEMENTED".equals(socket.getBookingStats(token).errorCode()), "통계 연결 준비 중");
    }

    // 실패한 확인 항목을 Eclipse 콘솔에 표시함
    private static void check(boolean passed, String description) {
        if (!passed) {
            throw new AssertionError(description);
        }
    }
}
