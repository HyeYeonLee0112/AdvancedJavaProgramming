package cinema.server.admin;

import cinema.dto.admin.AdminMovieErrorCode;
import cinema.dto.admin.AdminMovieSaveResult;
import cinema.protocol.AdminMovieProtocol;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.DateTimeException;

// 소켓의 입력을 읽어 서비스에 전달하고 명령에 맞는 응답을 전송함
public final class AdminMovieRequestHandler {
    private final AdminMovieService service;

    // 서버가 준비한 관리자 영화 서비스를 전달받아 사용함
    public AdminMovieRequestHandler(AdminMovieService service) {
        this.service = service;
    }

    // 목록 요청은 조회 응답으로, 나머지 세 요청은 저장 응답으로 구분함
    public void handle(String command, DataInputStream in, DataOutputStream out) throws IOException {
        String token = in.readUTF();
        boolean listing = AdminMovieProtocol.LIST.equals(command);
        if (listing) {
            AdminMovieProtocol.writeList(out, service.listMovies(token));
            return;
        }
        AdminMovieSaveResult result;
        try {
            result = switch (command) {
                case AdminMovieProtocol.REGISTER ->
                        service.registerMovie(token, AdminMovieProtocol.readRegistration(in));
                case AdminMovieProtocol.UPDATE ->
                        service.updateEndDate(token, in.readLong(), AdminMovieProtocol.readDate(in));
                case AdminMovieProtocol.RETIRE -> service.retireMovie(token, in.readLong());
                default -> AdminMovieSaveResult.failure(AdminMovieErrorCode.INVALID_INPUT);
            };
        } catch (DateTimeException malformed) {
            // 잘못 쓴 날짜가 종영일 미정으로 저장되는 것을 방지함
            result = AdminMovieSaveResult.failure(AdminMovieErrorCode.INVALID_INPUT);
        }
        AdminMovieProtocol.writeSave(out, result);
    }
}
