package cinema.dto.admin;

import java.util.List;

// 영화 등록, 종영일 변경과 즉시 종영의 결과를 영화 번호 또는 거절 사유로 전달함
public record AdminMovieSaveResult(
        boolean success, Long movieId, AdminMovieErrorCode errorCode, List<ScreeningConflict> conflicts
) {
    // 저장 성공에만 영화 번호를 허용하고 확정 예매로 거절한 경우에만 회차 목록을 요구함
    public AdminMovieSaveResult {
        conflicts = List.copyOf(conflicts);
        boolean validId = movieId != null && movieId > 0;
        boolean invalidSuccess = success && (!validId || errorCode != null);
        boolean invalidFailure = !success && (movieId != null || errorCode == null);
        boolean blocked = errorCode == AdminMovieErrorCode.ACTIVE_BOOKINGS;
        boolean hasConflicts = !conflicts.isEmpty();
        boolean invalidConflicts = blocked != hasConflicts;
        boolean invalidResult = invalidSuccess || invalidFailure || invalidConflicts;
        if (invalidResult) {
            throw new IllegalArgumentException("영화 저장 결과와 오류 코드 또는 충돌 회차가 일치하지 않습니다.");
        }
    }

    // 저장이 끝난 영화 번호를 반환함
    public static AdminMovieSaveResult success(long movieId) {
        return new AdminMovieSaveResult(true, movieId, null, List.of());
    }

    // 확정 예매 충돌 이외의 거절 사유를 반환함
    public static AdminMovieSaveResult failure(AdminMovieErrorCode errorCode) {
        return new AdminMovieSaveResult(false, null, errorCode, List.of());
    }

    // 판매 기간을 변경할 수 없는 원인이 된 회차를 함께 반환함
    public static AdminMovieSaveResult blocked(List<ScreeningConflict> conflicts) {
        return new AdminMovieSaveResult(false, null, AdminMovieErrorCode.ACTIVE_BOOKINGS, conflicts);
    }
}
