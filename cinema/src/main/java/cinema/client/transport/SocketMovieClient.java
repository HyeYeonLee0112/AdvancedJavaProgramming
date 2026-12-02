package cinema.client.transport;

import cinema.dto.movie.MovieDetail;
import cinema.dto.movie.MovieDetailResult;
import cinema.dto.movie.MovieErrorCode;
import cinema.dto.movie.MovieListResult;
import cinema.dto.movie.MovieSummary;
import cinema.protocol.MovieProtocol;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.time.DateTimeException;
import java.util.ArrayList;
import java.util.List;

// 영화 요청을 서버에 보내고 화면에서 사용할 응답으로 바꿈.
public final class SocketMovieClient implements MovieClient {
    private static final InetSocketAddress SERVER_ADDRESS = new InetSocketAddress("127.0.0.1", 5100);
    private static final int CONNECT_TIMEOUT_MILLIS = 2000;
    private static final int READ_TIMEOUT_MILLIS = 5000;

    // 목록 명령을 보내고 영화 개수만큼 요약 정보를 읽음.
    @Override
    public MovieListResult listMovies() {
        try (Socket socket = new Socket()) {
            connect(socket);
            DataOutputStream output = new DataOutputStream(socket.getOutputStream());
            output.writeUTF(MovieProtocol.LIST_MOVIES);
            output.flush();

            DataInputStream input = new DataInputStream(socket.getInputStream());
            boolean success = input.readBoolean();
            if (!success) {
                return listFailure(MovieErrorCode.valueOf(input.readUTF()));
            }

            int count = input.readInt();
            boolean isInvalidCount = count < 0;
            if (isInvalidCount)
                return listFailure(MovieErrorCode.SERVER_ERROR);

            List<MovieSummary> movies = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                movies.add(MovieProtocol.readSummary(input));
            }
            return new MovieListResult(true, movies, null);

        } catch (SocketTimeoutException timeout) {
            return listFailure(MovieErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return listFailure(MovieErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException error) {
            return listFailure(MovieErrorCode.SERVER_ERROR);
        }
    }

    // 상세 명령 뒤에 영화 번호를 보내고 응답을 읽음.
    @Override
    public MovieDetailResult getMovie(long movieId) {
        boolean isInvalidId = movieId <= 0;
        if (isInvalidId)
            return detailFailure(MovieErrorCode.INVALID_INPUT);


        try (Socket socket = new Socket()) {
            connect(socket);
            DataOutputStream output = new DataOutputStream(socket.getOutputStream());
            output.writeUTF(MovieProtocol.GET_MOVIE);
            output.writeLong(movieId);
            output.flush();

            DataInputStream input = new DataInputStream(socket.getInputStream());
            boolean success = input.readBoolean();
            if (!success)
                return detailFailure(MovieErrorCode.valueOf(input.readUTF()));


            MovieDetail movie = MovieProtocol.readDetail(input);
            return new MovieDetailResult(true, movie, null);
        } catch (SocketTimeoutException timeout) {
            return detailFailure(MovieErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return detailFailure(MovieErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException | DateTimeException error) {
            return detailFailure(MovieErrorCode.SERVER_ERROR);
        }
    }

    // 연결과 응답을 기다리는 시간을 별도로 설정함.
    private static void connect(Socket socket) throws IOException {
        socket.connect(SERVER_ADDRESS, CONNECT_TIMEOUT_MILLIS);
        socket.setSoTimeout(READ_TIMEOUT_MILLIS);
    }

    // 목록 요청의 오류를 빈 목록과 함께 반환함.
    private static MovieListResult listFailure(MovieErrorCode error) {
        return new MovieListResult(false, List.of(), error);
    }

    // 상세 정보를 받지 못한 이유를 결과에 담음.
    private static MovieDetailResult detailFailure(MovieErrorCode error) {
        return new MovieDetailResult(false, null, error);
    }
}