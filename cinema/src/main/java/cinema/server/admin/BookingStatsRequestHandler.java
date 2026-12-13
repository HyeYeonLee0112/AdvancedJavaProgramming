package cinema.server.admin;

import cinema.protocol.BookingStatsProtocol;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

// 관리자 통계 요청을 서비스에 전달하고 조회 결과를 소켓으로 응답함
public final class BookingStatsRequestHandler {
    private final BookingStatsService service;

    // 서버가 로그인 세션을 연결한 통계 서비스를 전달받아 사용함
    public BookingStatsRequestHandler(BookingStatsService service) {
        this.service = service;
    }

    // ServerMain이 명령을 읽은 뒤 전체 영화 조회에 필요한 관리자 토큰만 읽어 전달함
    public void handle(DataInputStream input, DataOutputStream output) throws IOException {
        String token = input.readUTF();
        var result = service.get(token);
        BookingStatsProtocol.write(output, result);
    }
}
