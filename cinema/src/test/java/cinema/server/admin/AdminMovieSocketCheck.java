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
import java.util.Objects;

// 별도 테스트 DB에 연결한 ServerMain을 먼저 실행하고 S13_EMAIL과 S13_PASSWORD에 테스트 관리자 계정을 지정함
// 실행할 때마다 테스트 영화 두 편을 등록해 관리자 카드 정보와 판매 상태를 확인함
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
            checkUpcomingMovie(token);
            checkMovieChanges(token);
        } finally {
            check(auth.logout(token).success(), "관리자 로그아웃");
        }
        check(ADMIN.listMovies(token).errorCode() == AdminMovieErrorCode.SESSION_EXPIRED, "로그아웃 후 조회 거절");
        System.out.println("PASS S13 영화 관리");
    }

    // 고객에게 공개되기 전에도 관리자 목록만으로 카드의 모든 항목을 표시할 수 있는지 검증함
    private static void checkUpcomingMovie(String token) {
        LocalDate release = LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(2);
        var request = new RegisterMovieRequest("S13 개봉 예정", "애니메이션", "12세 이상",
                97, release, release.plusDays(10), "");
        var created = ADMIN.registerMovie(token, request);
        check(created.success(), "개봉 예정작 등록 " + created.errorCode());
        var movie = findMovie(token, created.movieId());
        check(movie.status() == MovieStatus.UPCOMING, "개봉 예정 상태");
        check(request.endDate().equals(movie.endDate()), "개봉 예정작 종영일 유지");
        checkCard(movie, request);
    }

    // 등록한 영화 번호로만 요청하고 거절된 변경은 기존 날짜에 영향을 주지 않는지 확인함
    private static void checkMovieChanges(String token) {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
        LocalDate release = today.minusDays(2);
        var request = new RegisterMovieRequest("S13 확인용", "드라마", "전체 관람가", 120, release, null, "");
        var created = ADMIN.registerMovie(token, request);
        check(created.success(), "영화 등록 " + created.errorCode());
        long id = created.movieId();
        var movie = findMovie(token, id);
        check(movie.status() == MovieStatus.SHOWING && movie.endDate() == null, "종영일 미정으로 등록");
        checkCard(movie, request);

        // 과거 개봉일로 종영일을 정해 자동 종영과 당일 판매 허용을 기다리지 않고 확인함
        check(ADMIN.updateEndDate(token, id, release).success(), "개봉일 당일 종영 허용");
        var expired = findMovie(token, id);
        check(expired.status() == MovieStatus.ENDED, "종영일 경과 시 자동 종영");
        checkCard(expired, request);
        var invalid = ADMIN.updateEndDate(token, id, release.minusDays(1));
        check(invalid.errorCode() == AdminMovieErrorCode.INVALID_INPUT, "개봉 전 종영일 거절");
        check(release.equals(findMovie(token, id).endDate()), "거절 후 기존 날짜 유지");
        check(ADMIN.updateEndDate(token, id, today).success(), "자동 종영작의 종영일 연장");
        check(findMovie(token, id).status() == MovieStatus.SHOWING, "오늘까지 연장하면 판매 재개");
        check(ADMIN.updateEndDate(token, id, null).success(), "종영일 미정 복원");
        check(findMovie(token, id).endDate() == null, "목록에서 미정 확인");

        // 즉시 종영하더라도 기존 종영일을 보존하고 고객의 이전 상세 조회 결과는 폐기함
        LocalDate plannedEnd = today.plusDays(7);
        check(ADMIN.updateEndDate(token, id, plannedEnd).success(), "즉시 종영 전 판매 기간 지정");
        var customer = new SocketMovieClient();
        check(customer.getMovie(id).success(), "종영 직전 고객 상세 조회");
        check(ADMIN.retireMovie(token, id).success(), "즉시 종영");
        check(customer.getMovie(id).errorCode() == MovieErrorCode.MOVIE_NOT_FOUND, "종영 후 고객 상세 제외");
        var suspended = findMovie(token, id);
        check(suspended.status() == MovieStatus.SUSPENDED, "즉시 종영한 영화는 판매 중지로 표시");
        check(plannedEnd.equals(suspended.endDate()), "즉시 종영 후 예정된 종영일 보존");
        checkCard(suspended, request);

        // 수동 중지가 날짜 만료보다 우선하며 날짜를 다시 연장하거나 비워도 판매는 재개되지 않음
        checkSuspended(token, id, release);
        checkSuspended(token, id, plannedEnd.plusDays(1));
        checkSuspended(token, id, null);
    }

    // 날짜 저장의 성공 여부와 관리자 판매 상태, 고객 조회 결과를 따로 확인함
    private static void checkSuspended(String token, long id, LocalDate endDate) {
        check(ADMIN.updateEndDate(token, id, endDate).success(), "판매 중지 상태에서 종영일 변경");
        var movie = findMovie(token, id);
        check(Objects.equals(endDate, movie.endDate()), "변경한 종영일 저장");
        check(movie.status() == MovieStatus.SUSPENDED, "종영일 변경 후 수동 판매 중지 유지");
        var detail = new SocketMovieClient().getMovie(id);
        check(detail.errorCode() == MovieErrorCode.MOVIE_NOT_FOUND, "판매 중지 영화의 고객 상세 조회 거절");
    }

    // 소켓의 전송 순서가 바뀌거나 조회 필드가 빠지면 어떤 항목이 다른지 확인함
    private static void checkCard(AdminMovieSummary movie, RegisterMovieRequest request) {
        check(request.title().equals(movie.title()), "카드 제목");
        check(request.genre().equals(movie.genre()), "카드 장르");
        check(request.runtimeMinutes() == movie.runtimeMinutes(), "카드 상영시간");
        check(request.rating().equals(movie.rating()), "카드 관람등급");
        check(request.releaseDate().equals(movie.releaseDate()), "카드 개봉일");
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
