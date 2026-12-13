package cinema.server.admin;

import cinema.dto.admin.AdminErrorCode;
import cinema.dto.admin.BookingStatsResult;
import cinema.server.auth.AuthService;
import cinema.server.db.DbConnection;
import java.sql.SQLException;

// 관리자 권한을 확인하고 영화별 통계 조회 결과와 실패 사유를 구분해 반환함
public final class BookingStatsService {
    private final AuthService auth;
    private final BookingStatsDao dao = new BookingStatsDao();

    // 로그인할 때 세션을 발급한 인증 서비스를 공유함
    public BookingStatsService(AuthService auth) {
        this.auth = auth;
    }

    // 로그인 이후 권한이 회수될 수 있어 통계 조회 요청마다 세션과 현재 관리자 권한을 확인함
    BookingStatsResult get(String token) {
        var denied = auth.requireAdmin(token);
        boolean rejected = denied.isPresent();
        if (rejected) {
            return BookingStatsResult.failure(denied.orElseThrow());
        }

        // 예매 내역이 그대로여도 상영 종료 시 누적 관객이 달라지므로 매번 다시 집계함
        try (var connection = DbConnection.open()) {
            var movies = dao.list(connection);
            // 등록된 영화가 없으면 조회에 성공한 빈 목록을 반환함
            return new BookingStatsResult(null, movies);
        } catch (SQLException | IllegalStateException error) {
            return BookingStatsResult.failure(AdminErrorCode.SERVER_ERROR);
        }
    }
}
