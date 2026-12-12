package cinema.server.movie;

import cinema.dto.movie.MovieDetailResult;
import cinema.dto.movie.MovieErrorCode;
import cinema.dto.movie.MovieListResult;
import cinema.dto.movie.MovieSummary;
import cinema.dto.movie.SeatInfo;
import cinema.dto.movie.SeatMapErrorCode;
import cinema.dto.movie.SeatMapResult;
import cinema.dto.movie.ShowtimeListResult;
import cinema.dto.movie.ShowtimeQuery;
import cinema.dto.movie.ShowtimeSummary;
import cinema.protocol.MovieProtocol;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.sql.SQLException;
import java.time.DateTimeException;

// 소켓에서 영화·회차·좌석 조회 요청을 읽고 서비스 결과를 기존 전송 순서에 맞춰 응답함
public final class MovieRequestHandler {
    private final MovieService service;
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

    // 전송된 날짜와 시간대의 형식을 확인하고 회차 목록을 순서대로 전송함
    public void listShowtimes(DataInputStream input, DataOutputStream output) throws IOException {
        ShowtimeQuery query;
        try {
            query = MovieProtocol.readShowtimeQuery(input);
        } catch (IllegalArgumentException | DateTimeException error) {
            output.writeBoolean(false);
            output.writeUTF(MovieErrorCode.INVALID_INPUT.name());
            return;
        }
        ShowtimeListResult result = service.listShowtimes(query);
        boolean success = result.success();
        output.writeBoolean(success);
        if (!success) {
            output.writeUTF(result.errorCode().name());
            return;
        }
        output.writeInt(result.showtimes().size());
        for (ShowtimeSummary row : result.showtimes()) {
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
