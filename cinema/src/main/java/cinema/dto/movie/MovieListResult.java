package cinema.dto.movie;

import java.util.List;

// 상영작 목록과 조회에 실패한 이유를 화면에 전달함.
public record MovieListResult(boolean success, List<MovieSummary> movies, MovieErrorCode errorCode) {
    public MovieListResult {
        movies = List.copyOf(movies);

        // 성공·실패 규칙에 어긋나는지 검사한 결과를 담음.
        boolean isInvalidResponse;
        if (success) {
            // 성공이면 오류 코드가 비어 있어야 함.
            isInvalidResponse = (errorCode != null);
        } else {
            // 실패이면 오류 코드가 있고 영화 목록은 비어 있어야 함.
            isInvalidResponse = (errorCode == null)
                    || (!movies.isEmpty());
        }

        if (isInvalidResponse) {
            throw new IllegalArgumentException("영화 목록과 오류 코드가 조회 결과에 맞지 않습니다.");
        }
    }
}