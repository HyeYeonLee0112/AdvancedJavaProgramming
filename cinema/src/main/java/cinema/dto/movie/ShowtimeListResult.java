package cinema.dto.movie;

import java.util.List;

// 회차 조회 결과를 화면에 전달하며 회차가 없는 날과 조회에 실패한 경우를 구분함
public record ShowtimeListResult(
        boolean success, List<ShowtimeSummary> showtimes, MovieErrorCode errorCode
) {
    // 응답을 만든 뒤 원래 목록의 변경이 화면에 영향을 주지 않도록 복사함
    public ShowtimeListResult {
        showtimes = List.copyOf(showtimes);

        boolean isInvalidResponse;
        if (success) {
            // 회차가 없어도 정상 조회에 성공하면 오류 코드는 비어 있어야 함
            isInvalidResponse = errorCode != null;
        } else {
            // 실패하면 회차 목록은 비어 있고 실패 이유가 있어야 함
            isInvalidResponse = errorCode == null || !showtimes.isEmpty();
        }

        if (isInvalidResponse) {
            throw new IllegalArgumentException("회차 목록과 오류 코드가 조회 결과에 맞지 않습니다.");
        }
    }
}
