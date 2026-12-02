package cinema.dto.movie;

// 영화 한 편의 상세 조회 결과와 실패 이유를 담음.
public record MovieDetailResult(boolean success, MovieDetail movie, MovieErrorCode errorCode) {
    public MovieDetailResult {
        // 성공·실패 규칙에 어긋나는지 검사한 결과를 담음.
        boolean isInvalidResponse;
        if (success) {
            // 성공이면 영화 상세가 있고 오류 코드는 비어 있어야 함.
            isInvalidResponse = (movie == null)
                    || (errorCode != null);
        } else {
            // 실패이면 영화 상세는 비어 있고 오류 코드가 있어야 함.
            isInvalidResponse = (movie != null)
                    || (errorCode == null);
        }

        if (isInvalidResponse) {
            throw new IllegalArgumentException("영화 상세와 오류 코드가 조회 결과에 맞지 않습니다.");
        }
    }
}