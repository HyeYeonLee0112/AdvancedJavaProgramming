package cinema.server.movie;

import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieDetailResult;
import cinema.dto.movie.MovieErrorCode;
import cinema.dto.movie.MovieListResult;
import cinema.dto.movie.MovieSummary;
import cinema.dto.movie.SeatInfo;
import cinema.dto.movie.SeatMapErrorCode;
import cinema.dto.movie.SeatMapResult;
import cinema.dto.movie.SeatStatus;
import cinema.dto.movie.ShowtimeListResult;
import cinema.dto.movie.ShowtimeQuery;
import cinema.dto.movie.ShowtimeStatus;
import cinema.dto.movie.ShowtimeSummary;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

// 고객의 영화 조회 조건과 회차 상태를 판단하고 영화 상세만 캐시에 보관함
public final class MovieService {
    private static final Duration DETAIL_TTL = Duration.ofMinutes(5);
    private final MovieDao movies = new MovieDao();
    private final ShowtimeDao showtimes = new ShowtimeDao();
    private final SeatMapDao seatMaps = new SeatMapDao();
    private final MovieDetailCache details;

    // 같은 영화의 동시 조회는 한 번으로 합치고 성공한 상세를 5분간 재사용함
    public MovieService() {
        details = new MovieDetailCache(this::loadDetail, DETAIL_TTL);
    }

    // 캐시 만료와 동시 요청을 검증할 때 별도로 준비한 캐시를 사용함
    MovieService(MovieDetailCache details) {
        this.details = details;
    }

    // 상영작 목록은 매번 조회하고 표시할 영화가 없으면 빈 목록으로 응답함
    MovieListResult listMovies() {
        try {
            List<MovieSummary> summaries = new ArrayList<>();
            for (MovieDao.MovieRow movie : movies.listMovies()) {
                summaries.add(toSummary(movie));
            }
            return new MovieListResult(true, summaries, null);
        } catch (SQLException | IllegalStateException error) {
            System.err.println("상영작 목록을 조회하지 못했습니다.");
            return new MovieListResult(false, List.of(), MovieErrorCode.SERVER_ERROR);
        }
    }

    // 영화 카드와 상세 화면에 같은 기본 정보와 정렬 값을 전달함
    private static MovieSummary toSummary(MovieDao.MovieRow movie) {
        return new MovieSummary(movie.movieId(), movie.title(), movie.englishTitle(), movie.searchAlias(),
                movie.genre(), movie.rating(), movie.runtimeMinutes(), movie.posterRef(),
                movie.releaseDate(), movie.rerelease(), movie.audienceCount(), movie.score());
    }

    // 캐시에 없는 영화만 조회해 완성된 상세 정보를 같은 영화의 요청들이 공유하게 함
    private Optional<MovieDetail> loadDetail(long movieId) throws SQLException {
        Optional<MovieDao.DetailRow> result = movies.getMovie(movieId);
        boolean missing = result.isEmpty();
        if (missing) {
            return Optional.empty();
        }
        MovieDao.DetailRow row = result.orElseThrow();
        return Optional.of(new MovieDetail(toSummary(row.movie()), row.synopsis(), row.officialUrl(), row.backdropRef()));
    }

    // 잘못된 번호와 조회 대상에 없는 영화를 구분해 상세 조회 결과를 반환함
    MovieDetailResult getMovie(long movieId) {
        boolean invalidId = movieId <= 0;
        if (invalidId) {
            return new MovieDetailResult(false, null, MovieErrorCode.INVALID_INPUT);
        }

        try {
            Optional<MovieDetail> movie = details.get(movieId);
            boolean missing = movie.isEmpty();
            if (missing) {
                return new MovieDetailResult(false, null, MovieErrorCode.MOVIE_NOT_FOUND);
            }
            return new MovieDetailResult(true, movie.orElseThrow(), null);
        } catch (SQLException | IllegalStateException error) {
            System.err.println("영화 상세를 조회하지 못했습니다.");
            return new MovieDetailResult(false, null, MovieErrorCode.SERVER_ERROR);
        }
    }

    // 영화 정보 변경이 DB에 확정된 뒤 호출하면 해당 영화만 다음 요청에서 다시 조회함
    public void invalidateMovie(long movieId) {
        details.invalidate(movieId);
    }

    // 잔여석이 계속 바뀌므로 회차 목록은 조회 시점의 DB 결과로 구성함
    ShowtimeListResult listShowtimes(ShowtimeQuery query) {
        boolean invalidQuery = query == null || !query.isValid();
        if (invalidQuery) {
            return new ShowtimeListResult(false, List.of(), MovieErrorCode.INVALID_INPUT);
        }

        try {
            List<ShowtimeSummary> summaries = new ArrayList<>();
            for (ShowtimeDao.ShowtimeRow row : showtimes.listShowtimes(query)) {
                summaries.add(toSummary(row));
            }
            return new ShowtimeListResult(true, summaries, null);
        } catch (SQLException | IllegalStateException error) {
            System.err.println("상영 회차를 조회하지 못했습니다.");
            return new ShowtimeListResult(false, List.of(), MovieErrorCode.SERVER_ERROR);
        }
    }

    // 이미 시작한 회차는 잔여석과 관계없이 마감하고 시작 전에는 매진 여부를 구분함
    private static ShowtimeSummary toSummary(ShowtimeDao.ShowtimeRow row) {
        int remaining = row.totalSeats() - row.occupiedSeats();
        boolean started = row.started();
        boolean soldOut = remaining == 0;
        ShowtimeStatus status = ShowtimeStatus.AVAILABLE;
        if (started) {
            status = ShowtimeStatus.CLOSED;
        } else if (soldOut) {
            status = ShowtimeStatus.SOLD_OUT;
        }
        return new ShowtimeSummary(row.showtimeId(), row.movieId(), row.title(), row.auditoriumName(),
                row.startsAt(), row.endsAt(), row.totalSeats(), remaining, status);
    }

    // 존재하는 회차 중 상영 시작 전인 경우에만 현재 좌석을 반환함
    SeatMapResult getSeatMap(long showtimeId) {
        boolean invalidId = showtimeId <= 0;
        if (invalidId) {
            return SeatMapResult.failure(SeatMapErrorCode.INVALID_INPUT);
        }

        try {
            Optional<SeatMapDao.SeatMap> result = seatMaps.getSeatMap(showtimeId);
            boolean missing = result.isEmpty();
            if (missing) {
                return SeatMapResult.failure(SeatMapErrorCode.SHOWTIME_NOT_FOUND);
            }
            SeatMapDao.SeatMap map = result.orElseThrow();
            boolean started = map.started();
            if (started) {
                return SeatMapResult.failure(SeatMapErrorCode.SHOWTIME_CLOSED);
            }
            // 조회한 행·열 순서를 유지하면서 예매 가능한 회차의 좌석만 화면에 전달함
            List<SeatInfo> seats = new ArrayList<>();
            for (SeatMapDao.SeatRow seat : map.seats()) {
                seats.add(new SeatInfo(seat.seatId(), seat.row(), seat.number(), SeatStatus.valueOf(seat.status())));
            }
            return new SeatMapResult(true, seats, null);
        } catch (SQLException | IllegalStateException error) {
            System.err.println("좌석 배치를 조회하지 못했습니다.");
            return SeatMapResult.failure(SeatMapErrorCode.SERVER_ERROR);
        }
    }
}
