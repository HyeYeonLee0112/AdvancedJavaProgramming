package cinema.client.transport;

import cinema.dto.movie.MovieDetailResult;
import cinema.dto.movie.MovieListResult;
import cinema.dto.movie.SeatMapResult;
import cinema.dto.movie.ShowtimeListResult;
import cinema.dto.movie.ShowtimeQuery;

// 화면에서 영화 목록·상세, 회차와 좌석을 조회할 때 사용함
public interface MovieClient {
    // 표시 순서대로 정렬한 상영작 목록을 반환함.
    MovieListResult listMovies();

    // 선택한 상영작의 상세 정보를 반환함.
    MovieDetailResult getMovie(long movieId);

    // 관람일에 해당하는 회차를 시작 시각 순서대로 반환함
    ShowtimeListResult listShowtimes(ShowtimeQuery query);

    // 선택한 회차의 좌석 배치와 현재 점유 상태를 반환함
    SeatMapResult getSeatMap(long showtimeId);
}
