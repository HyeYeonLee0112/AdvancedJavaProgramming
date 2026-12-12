package cinema.server.admin;

import cinema.client.transport.SocketAdminClient;
import cinema.client.transport.SocketAuthClient;
import cinema.client.transport.SocketMovieClient;
import cinema.dto.admin.AdminMovieErrorCode;
import cinema.dto.admin.AdminMovieSummary;
import cinema.dto.admin.AdminMovieSummary.MovieStatus;
import cinema.dto.admin.RegisterMovieRequest;
import cinema.dto.auth.LoginRequest;
import cinema.dto.movie.MovieErrorCode;
import java.time.LocalDate;
import java.time.ZoneId;

// 별도 테스트 DB에 연결한 ServerMain을 먼저 실행하고 S13_EMAIL과 S13_PASSWORD에 테스트 관리자 계정을 지정함
// 실행할 때마다 영화 한 편을 등록해 판매 기간을 바꾸고 종영한 뒤 관리자 목록에 남는지 확인함
public final class AdminMovieSocketCheck {
    private static final SocketAdminClient ADMIN = new SocketAdminClient();

    // 관리자 로그인부터 로그아웃한 세션의 재사용 거절까지 실제 소켓으로 확인함
    public static void main(String[] args) {
        String email = System.getenv("S13_EMAIL");
        String password = System.getenv("S13_PASSWORD");
        boolean missingEmail = email == null || email.isBlank();
        boolean missingPassword = password == null || password.isBlank();
        check(!missingEmail && !missingPassword, "테스트 관리자 S13_EMAIL과 S13_PASSWORD를 설정하세요.");

        var auth = new SocketAuthClient();
        var login = auth.loginAdmin(new LoginRequest(email, password));
        check(login.success(), "관리자 로그인 " + login.errorCode());
        String token = login.sessionToken();
        try {
            checkMovieChanges(token);
        } finally {
            check(auth.logout(token).success(), "관리자 로그아웃");
        }
        check(ADMIN.listMovies(token).errorCode() == AdminMovieErrorCode.SESSION_EXPIRED, "로그아웃 후 조회 거절");
        System.out.println("PASS S13 영화 관리");
    }

    // 등록한 영화 번호로만 요청하고 거절된 변경은 기존 날짜에 영향을 주지 않는지 확인함
    private static void checkMovieChanges(String token) {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
        var request = new RegisterMovieRequest("S13 확인용", "드라마", "전체 관람가", 120, today, null, "");
        var created = ADMIN.registerMovie(token, request);
        check(created.success(), "영화 등록 " + created.errorCode());
        long id = created.movieId();
        var movie = findMovie(token, id);
        check(movie.status() == MovieStatus.SHOWING && movie.endDate() == null, "종영일 미정으로 등록");

        check(ADMIN.updateEndDate(token, id, today).success(), "개봉일 당일 종영 허용");
        var invalid = ADMIN.updateEndDate(token, id, today.minusDays(1));
        check(invalid.errorCode() == AdminMovieErrorCode.INVALID_INPUT, "개봉 전 종영일 거절");
        check(today.equals(findMovie(token, id).endDate()), "거절 후 기존 날짜 유지");
        check(ADMIN.updateEndDate(token, id, null).success(), "종영일 미정 복원");
        check(findMovie(token, id).endDate() == null, "목록에서 미정 확인");

        // 고객이 방금 본 영화라도 종영 직후에는 이전 상세 정보를 다시 반환하면 안 됨
        var customer = new SocketMovieClient();
        check(customer.getMovie(id).success(), "종영 직전 고객 상세 조회");
        check(ADMIN.retireMovie(token, id).success(), "즉시 종영");
        check(customer.getMovie(id).errorCode() == MovieErrorCode.MOVIE_NOT_FOUND, "종영 후 고객 상세 제외");
        check(findMovie(token, id).status() == MovieStatus.ENDED, "관리자 목록에서 종영작 유지");
    }

    // 같은 제목으로 반복 실행해도 이번 실행에서 받은 영화 번호로만 비교함
    private static AdminMovieSummary findMovie(String token, long id) {
        var list = ADMIN.listMovies(token);
        check(list.success(), "관리자 영화 목록 " + list.errorCode());
        for (var movie : list.movies()) {
            boolean target = movie.movieId() == id;
            if (target) {
                return movie;
            }
        }
        throw new AssertionError("등록한 영화가 관리자 목록에 없습니다. " + id);
    }

    // 어느 단계에서 실제 결과가 달랐는지 표시하고 중단함
    private static void check(boolean passed, String step) {
        if (!passed) {
            throw new AssertionError(step);
        }
    }
}
