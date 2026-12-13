package cinema.server.admin;

import cinema.protocol.ScreeningStatusProtocol;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

// 소켓에서 관리자 회차 현황 요청을 읽고 서비스가 반환한 결과만 전송함
public final class ScreeningStatusRequestHandler {
    private final ScreeningStatusService service;

    // 서버가 로그인 세션을 연결한 서비스를 전달받아 사용함
    public ScreeningStatusRequestHandler(ScreeningStatusService service) {
        this.service = service;
    }

    // ServerMain이 명령을 읽었으므로 토큰과 회차 번호부터 순서대로 읽음
    public void handle(DataInputStream input, DataOutputStream output) throws IOException {
        String token = input.readUTF();
        long screeningId = input.readLong();
        var result = service.get(token, screeningId);
        ScreeningStatusProtocol.write(output, result);
    }
}
