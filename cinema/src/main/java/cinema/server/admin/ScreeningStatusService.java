package cinema.server.admin;

import cinema.dto.admin.AdminErrorCode;
import cinema.dto.admin.ScreeningStatusResult;
import cinema.server.auth.AuthService;
import cinema.server.db.DbConnection;
import java.sql.SQLException;

// 관리자만 회차 현황을 조회하게 하고 회차 없음과 DB 오류를 구분함
public final class ScreeningStatusService {
    private final AuthService auth;
    private final ScreeningStatusDao dao = new ScreeningStatusDao();

    // 로그인 시 세션을 발급한 인증 서비스를 공유함
    public ScreeningStatusService(AuthService auth) {
        this.auth = auth;
    }

    // 권한이 회수된 사용자에게 회차 정보가 노출되지 않도록 요청마다 현재 권한부터 확인함
    ScreeningStatusResult get(String token, long screeningId) {
        var denied = auth.requireAdmin(token);
        boolean rejected = denied.isPresent();
        if (rejected) {
            return ScreeningStatusResult.failure(denied.orElseThrow());
        }
        boolean invalidId = screeningId <= 0;
        if (invalidId) {
            return ScreeningStatusResult.failure(AdminErrorCode.INVALID_INPUT);
        }

        // 예매 취소와 임시 확보 만료를 바로 반영하기 위해 매번 새로 조회함
        try (var connection = DbConnection.open()) {
            var status = dao.find(connection, screeningId);
            boolean missing = status == null;
            if (missing) {
                return ScreeningStatusResult.failure(AdminErrorCode.SCREENING_NOT_FOUND);
            }
            return new ScreeningStatusResult(null, status);
        } catch (SQLException | IllegalStateException error) {
            return ScreeningStatusResult.failure(AdminErrorCode.SERVER_ERROR);
        }
    }
}
