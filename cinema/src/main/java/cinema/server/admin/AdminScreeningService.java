package cinema.server.admin;

import cinema.dto.admin.ScreeningResult;
import cinema.server.auth.AuthService;
import cinema.server.db.DbConnection;
import java.sql.SQLException;
import java.time.LocalDate;

// 관리자 권한과 회차 편성 규칙을 확인하고 변경이 모두 성공한 경우에만 저장을 확정함
public final class AdminScreeningService {
    private final AuthService auth;
    private final AdminScreeningDao dao = new AdminScreeningDao();

    // 로그인 때 발급한 세션으로 매 요청의 관리자 권한을 확인함
    public AdminScreeningService(AuthService auth) {
        this.auth = auth;
    }

    // 다음 날 자정까지 MySQL에서 조회할 수 있는 날짜인지 확인함
    private boolean validDay(LocalDate day) {
        return day != null && day.getYear() >= 1000 && day.isBefore(LocalDate.of(9999, 12, 31));
    }

    // 편성 여부와 관계없이 전체 상영관과 선택한 날짜에 시작하는 회차를 함께 반환함
    ScreeningResult list(String token, LocalDate date) {
        var denied = auth.requireAdmin(token);
        boolean rejected = denied.isPresent();
        if (rejected) {
            return ScreeningResult.failure(denied.orElseThrow().name());
        }
        boolean invalidDate = !validDay(date);
        if (invalidDate) {
            return ScreeningResult.failure("INVALID_INPUT");
        }

        try (var connection = DbConnection.open()) {
            return ScreeningResult.listed(dao.halls(connection), dao.day(connection, date));
        } catch (SQLException | IllegalStateException error) {
            return ScreeningResult.failure("SERVER_ERROR");
        }
    }
}
