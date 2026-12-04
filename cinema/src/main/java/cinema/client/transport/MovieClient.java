package cinema.client.transport;

import cinema.dto.movie.MovieDetailResult;
import cinema.dto.movie.MovieListResult;
import cinema.dto.movie.ShowtimeListResult;
import cinema.dto.movie.ShowtimeQuery;

// 화면이 영화 목록과 상세를 요청할 때 사용할 메서드
public interface MovieClient {
    // 표시 순서대로 정렬한 상영작 목록을 반환함.
    MovieListResult listMovies();

    // 선택한 상영작의 상세 정보를 반환함.
    MovieDetailResult getMovie(long movieId);

    // 관람일에 해당하는 회차를 시작 시각 순서대로 반환함
    ShowtimeListResult listShowtimes(ShowtimeQuery query);
}
