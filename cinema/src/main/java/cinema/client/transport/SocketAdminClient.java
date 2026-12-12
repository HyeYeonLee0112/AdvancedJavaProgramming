package cinema.client.transport;

import cinema.dto.admin.AdminMovieErrorCode;
import cinema.dto.admin.AdminMovieListResult;
import cinema.dto.admin.AdminMovieSaveResult;
import cinema.dto.admin.RegisterMovieRequest;
import cinema.protocol.AdminMovieProtocol;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.time.DateTimeException;
import java.time.LocalDate;

// 관리자 요청마다 소켓을 열고 명령에 맞는 응답을 읽은 뒤 연결을 정리함
public final class SocketAdminClient implements AdminClient {
    private static final InetSocketAddress SERVER_ADDRESS = new InetSocketAddress("127.0.0.1", 5100);
    private static final int CONNECT_TIMEOUT_MILLIS = 2000;
    private static final int READ_TIMEOUT_MILLIS = 5000;

    // 연결한 뒤 모든 요청의 앞부분인 명령과 토큰을 순서대로 전송함
    private DataOutputStream start(Socket socket, String command, String token) throws IOException {
        socket.connect(SERVER_ADDRESS, CONNECT_TIMEOUT_MILLIS);
        socket.setSoTimeout(READ_TIMEOUT_MILLIS);
        var out = new DataOutputStream(socket.getOutputStream());
        out.writeUTF(command);
        out.writeUTF(token == null ? "" : token);
        return out;
    }

    // 관리자 목록에는 영화 번호나 날짜를 보내지 않고 목록 응답만 읽음
    @Override
    public AdminMovieListResult listMovies(String token) {
        try (var socket = new Socket()) {
            start(socket, AdminMovieProtocol.LIST, token).flush();
            return AdminMovieProtocol.readList(new DataInputStream(socket.getInputStream()));
        } catch (SocketTimeoutException timeout) {
            return AdminMovieListResult.failure(AdminMovieErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return AdminMovieListResult.failure(AdminMovieErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException | DateTimeException error) {
            return AdminMovieListResult.failure(AdminMovieErrorCode.SERVER_ERROR);
        }
    }

    // 등록 요청을 전송하기 전 기본 입력을 검사함
    @Override
    public AdminMovieSaveResult registerMovie(String token, RegisterMovieRequest request) {
        boolean invalid = request == null || !request.isValid();
        if (invalid) {
            return AdminMovieSaveResult.failure(AdminMovieErrorCode.INVALID_INPUT);
        }
        return save(AdminMovieProtocol.REGISTER, token, request, 0, null);
    }

    // 종영일을 비울 때도 변경 명령을 사용함
    @Override
    public AdminMovieSaveResult updateEndDate(String token, long movieId, LocalDate endDate) {
        return save(AdminMovieProtocol.UPDATE, token, null, movieId, endDate);
    }

    // 즉시 종영은 별도 명령으로 구분함
    @Override
    public AdminMovieSaveResult retireMovie(String token, long movieId) {
        return save(AdminMovieProtocol.RETIRE, token, null, movieId, null);
    }

    // 연결이 끊긴 경우 이미 등록됐을 수 있으므로 자동으로 다시 보내지 않음
    // 명령마다 필요한 입력만 기록하고 세 명령의 공통 저장 응답을 읽음
    private AdminMovieSaveResult save(String command, String token, RegisterMovieRequest request,
                                      long movieId, LocalDate endDate) {
        try (var socket = new Socket()) {
            var out = start(socket, command, token);
            switch (command) {
                case AdminMovieProtocol.REGISTER -> AdminMovieProtocol.writeRegistration(out, request);
                case AdminMovieProtocol.UPDATE -> {
                    out.writeLong(movieId);
                    AdminMovieProtocol.writeDate(out, endDate);
                }
                case AdminMovieProtocol.RETIRE -> out.writeLong(movieId);
                default -> throw new IllegalArgumentException("알 수 없는 저장 명령입니다.");
            }
            out.flush();
            return AdminMovieProtocol.readSave(new DataInputStream(socket.getInputStream()));
        } catch (SocketTimeoutException timeout) {
            return AdminMovieSaveResult.failure(AdminMovieErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return AdminMovieSaveResult.failure(AdminMovieErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException | DateTimeException error) {
            return AdminMovieSaveResult.failure(AdminMovieErrorCode.SERVER_ERROR);
        }
    }
}
