package cinema.server.movie;

import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieErrorCode;
import cinema.dto.movie.MovieSummary;
import cinema.dto.movie.SeatInfo;
import cinema.dto.movie.SeatMapErrorCode;
import cinema.dto.movie.SeatMapResult;
import cinema.dto.movie.ShowtimeQuery;
import cinema.dto.movie.ShowtimeSummary;
import cinema.protocol.MovieProtocol;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.sql.SQLException;
import java.time.DateTimeException;
import java.time.Duration;
import java.util.List;

// 영화 요청을 확인하고 DB 조회 결과나 실패 이유를 소켓으로 보냄.
public final class MovieRequestHandler {
    private final MovieDao movies = new MovieDao();
    private final ShowtimeDao showtimes = new ShowtimeDao();
    private final SeatMapDao seatMaps = new SeatMapDao();
    // 시연용 5분 동안 상세 성공 결과를 공유함. 목록은 계속 직접 조회함.
    private final MovieDetailCache details = new MovieDetailCache(movies::getMovie, Duration.ofMinutes(5));

    // DB 조회를 완료한 뒤 목록 응답의 성공 여부와 데이터 또는 오류를 기록함.
    public void listMovies(DataOutputStream output) throws IOException {
        List<MovieSummary> results;
        try {
            results = movies.listMovies();
        } catch (SQLException | IllegalStateException error) {
            System.err.println("상영작 목록을 조회하지 못했습니다.");
            writeFailure(output, MovieErrorCode.SERVER_ERROR);
            return;
        }

        output.writeBoolean(true);
        output.writeInt(results.size());
        for (MovieSummary movie : results) {
            MovieProtocol.writeSummary(output, movie);
        }
    }

    // 영화 번호를 확인하고 상세 데이터 또는 조회 실패 이유를 기록함.
    public void getMovie(DataInputStream input, DataOutputStream output) throws IOException {
        long movieId = input.readLong();
        boolean isInvalidId = movieId <= 0;
        if (isInvalidId) {
            writeFailure(output, MovieErrorCode.INVALID_INPUT);
            return;
        }

        MovieDetail movie;
        try {
            movie = details.get(movieId).orElse(null);
        } catch (SQLException | IllegalStateException error) {
            System.err.println("영화 상세를 조회하지 못했습니다.");
            writeFailure(output, MovieErrorCode.SERVER_ERROR);
            return;
        }

        boolean isMovieMissing = movie == null;
        if (isMovieMissing) {
            writeFailure(output, MovieErrorCode.MOVIE_NOT_FOUND);
            return;
        }

        output.writeBoolean(true);
        MovieProtocol.writeDetail(output, movie);
    }

    // 인증 응답과 같은 형식으로 실패 여부와 오류 코드 문자열을 기록함.
    private static void writeFailure(DataOutputStream output, MovieErrorCode error) throws IOException {
        output.writeBoolean(false);
        output.writeUTF(error.name());
    }

    // 로그인 전에도 조회할 수 있으며 잔여석은 요청 시점의 DB 값으로 계산함
    public void listShowtimes(DataInputStream input, DataOutputStream output) throws IOException {
        ShowtimeQuery query;
        try {
            query = MovieProtocol.readShowtimeQuery(input);
        } catch (IllegalArgumentException | DateTimeException error) {
            writeFailure(output, MovieErrorCode.INVALID_INPUT);
            return;
        }
        boolean isInvalidQuery = !query.isValid();
        if (isInvalidQuery) {
            writeFailure(output, MovieErrorCode.INVALID_INPUT);
            return;
        }

        List<ShowtimeSummary> results;
        try {
            results = showtimes.listShowtimes(query);
        } catch (SQLException | IllegalStateException error) {
            System.err.println("상영 회차를 조회하지 못했습니다.");
            writeFailure(output, MovieErrorCode.SERVER_ERROR);
            return;
        }
        output.writeBoolean(true);
        output.writeInt(results.size());
        for (ShowtimeSummary row : results) {
            MovieProtocol.writeShowtime(output, row);
        }
    }

    // 로그인 없이 회차별 좌석 상태를 조회할 수 있도록 처리함
    public void getSeatMap(DataInputStream input, DataOutputStream output) throws IOException {
        long showtimeId = input.readLong();
        boolean invalidId = showtimeId <= 0;
        if (invalidId) {
            output.writeBoolean(false);
            output.writeUTF(SeatMapErrorCode.INVALID_INPUT.name());
            return;
        }

        SeatMapResult result;
        try {
            result = seatMaps.getSeatMap(showtimeId);
        } catch (SQLException | IllegalStateException error) {
            System.err.println("좌석 배치를 조회하지 못했습니다.");
            result = SeatMapResult.failure(SeatMapErrorCode.SERVER_ERROR);
        }

        output.writeBoolean(result.success());
        if (!result.success()) {
            output.writeUTF(result.errorCode().name());
            return;
        }
        output.writeInt(result.seats().size());
        for (SeatInfo seat : result.seats()) {
            MovieProtocol.writeSeat(output, seat);
        }
    }
}
