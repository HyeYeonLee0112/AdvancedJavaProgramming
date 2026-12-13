package cinema.server.admin;

import cinema.dto.admin.AdminErrorCode;
import cinema.dto.admin.ScreeningResult;
import cinema.protocol.AdminScreeningProtocol;
import cinema.server.admin.AdminScreeningService.Action;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.DateTimeException;
import java.time.LocalDate;

// 시간표 명령에 맞는 요청값을 읽고 권한과 편성 규칙은 서비스에서 검사한 뒤 결과를 전송함
public final class AdminScreeningRequestHandler {
    private final AdminScreeningService service;

    // 기존 로그인 세션을 사용하는 편성 서비스를 전달받아 공유함
    public AdminScreeningRequestHandler(AdminScreeningService service) {
        this.service = service;
    }

    // 서버에서 명령을 읽은 뒤이므로 토큰부터 읽고 요청마다 응답을 한 번만 전송함
    public void handle(String command, DataInputStream in, DataOutputStream out) throws IOException {
        String token = in.readUTF();
        ScreeningResult result;
        try {
            result = switch (command) {
                case AdminScreeningProtocol.LIST -> service.list(token, LocalDate.parse(in.readUTF()));
                case AdminScreeningProtocol.CREATE ->
                        service.save(token, Action.CREATE, in.readLong(), AdminScreeningProtocol.readEdit(in));
                case AdminScreeningProtocol.UPDATE ->
                        service.save(token, Action.UPDATE, in.readLong(), AdminScreeningProtocol.readEdit(in));
                case AdminScreeningProtocol.DELETE -> service.save(token, Action.DELETE, in.readLong(), null);
                default -> ScreeningResult.failure(AdminErrorCode.INVALID_INPUT);
            };
        } catch (DateTimeException | IllegalArgumentException malformed) {
            // 날짜나 편집 방식이 잘못된 경우 편성을 변경하지 않고 입력 오류로 응답함
            result = ScreeningResult.failure(AdminErrorCode.INVALID_INPUT);
        }
        AdminScreeningProtocol.write(out, result);
    }
}
