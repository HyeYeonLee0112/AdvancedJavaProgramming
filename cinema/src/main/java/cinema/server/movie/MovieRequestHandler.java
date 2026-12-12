package cinema.server.movie;

import cinema.dto.movie.MovieDetailResult;
import cinema.dto.movie.MovieErrorCode;
import cinema.dto.movie.MovieListResult;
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
import java.util.List;

// 소켓에서 영화·회차·좌석 조회 요청을 읽고 서비스 결과를 기존 전송 순서에 맞춰 응답함
public final class MovieRequestHandler {
    private final MovieService service;
    private final ShowtimeDao showtimes = new ShowtimeDao();
    private final SeatMapDao seatMaps = new SeatMapDao();

    // 처리기를 단독으로 생성할 때에도 같은 조회 규칙을 적용함
    public MovieRequestHandler() {
        this(new MovieService());
    }

    // 서버에서 생성한 영화 서비스를 모든 조회 요청이 공유함
    public MovieRequestHandler(MovieService service) {
        this.service = service;
    }

    // 영화 목록이 비어 있어도 성공 여부와 목록 크기를 전송함
    public void listMovies(DataOutputStream output) throws IOException {
        MovieListResult result = service.listMovies();
        boolean success = result.success();
        output.writeBoolean(success);
        if (!success) {
            output.writeUTF(result.errorCode().name());
            return;
        }
        output.writeInt(result.movies().size());
        for (MovieSummary movie : result.movies()) {
            MovieProtocol.writeSummary(output, movie);
        }
    }

    // 영화 번호를 읽고 상세 정보 또는 오류 코드를 전송함
    public void getMovie(DataInputStream input, DataOutputStream output) throws IOException {
        long movieId = input.readLong();
        MovieDetailResult result = service.getMovie(movieId);
        boolean success = result.success();
        output.writeBoolean(success);
        if (success) {
            MovieProtocol.writeDetail(output, result.movie());
        } else {
            output.writeUTF(result.errorCode().name());
        }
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
