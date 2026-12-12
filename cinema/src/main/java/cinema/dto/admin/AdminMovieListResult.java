package cinema.dto.admin;

import java.util.List;

// 관리자가 조회한 전체 영화 목록과 조회 실패 사유를 전달함
public record AdminMovieListResult(
        boolean success, List<AdminMovieSummary> movies, AdminMovieErrorCode errorCode
) {
    // 빈 목록도 성공할 수 있지만 조회 실패에는 오류 코드만 전달하도록 검사함
    public AdminMovieListResult {
        movies = List.copyOf(movies);
        boolean invalidSuccess = success && errorCode != null;
        boolean invalidFailure = !success && (errorCode == null || !movies.isEmpty());
        boolean invalidResult = invalidSuccess || invalidFailure || errorCode == AdminMovieErrorCode.ACTIVE_BOOKINGS;
        if (invalidResult) {
            throw new IllegalArgumentException("관리자 영화 목록과 오류 코드가 일치하지 않습니다.");
        }
    }

    // 종영작을 포함해 조회한 목록을 반환함
    public static AdminMovieListResult success(List<AdminMovieSummary> movies) {
        return new AdminMovieListResult(true, movies, null);
    }

    // 조회 실패 시 빈 목록과 오류 코드를 반환함
    public static AdminMovieListResult failure(AdminMovieErrorCode errorCode) {
        return new AdminMovieListResult(false, List.of(), errorCode);
    }
}
