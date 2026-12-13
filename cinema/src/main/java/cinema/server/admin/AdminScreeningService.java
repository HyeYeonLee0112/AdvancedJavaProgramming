package cinema.server.admin;

import cinema.dto.admin.ScreeningCard;
import cinema.dto.admin.ScreeningEdit;
import cinema.dto.admin.ScreeningEdit.Mode;
import cinema.dto.admin.ScreeningResult;
import cinema.server.auth.AuthService;
import cinema.server.db.DbConnection;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;

// 관리자 권한과 회차 편성 규칙을 확인하고 변경이 모두 성공한 경우에만 저장을 확정함
public final class AdminScreeningService {
    private final AuthService auth;
    private final AdminScreeningDao dao = new AdminScreeningDao();
    private final AdminMovieDao movies = new AdminMovieDao();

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

    // 드래그는 같은 날만 허용하며 영화별 시간표에서는 상영관도 유지함
    private boolean validMove(ScreeningCard original, ScreeningEdit edit) {
        boolean form = edit.mode() == Mode.FORM;
        if (form) {
            return true;
        }
        boolean sameDay = original.start().toLocalDate().equals(edit.start().toLocalDate());
        boolean sameHall = original.hallId() == edit.hallId();
        return sameDay && (edit.mode() == Mode.HALL_DRAG || sameHall);
    }

    // 배치할 시간과 상영 기간을 검사하고 다른 회차와 겹치지 않을 때만 저장함
    private ScreeningResult place(
            Connection connection, long movieId, AdminMovieDao.PeriodRow period,
            ScreeningCard original, ScreeningEdit edit
    ) throws SQLException {
        boolean replacing = original != null;
        boolean invalidMove = replacing && !validMove(original, edit);
        if (invalidMove) {
            return ScreeningResult.failure("INVALID_MOVE");
        }
        var start = edit.start();
        boolean past = !start.isAfter(dao.now(connection));
        if (past) {
            return ScreeningResult.failure("ALREADY_STARTED");
        }

        // 종영일 밤에 시작해서 자정을 넘기는 회차도 시작일 기준으로 편성을 허용함
        var day = start.toLocalDate();
        boolean beforeRelease = day.isBefore(period.releaseDate());
        boolean afterEnd = period.endDate() != null && day.isAfter(period.endDate());
        boolean outsidePeriod = !period.enabled() || beforeRelease || afterEnd;
        if (outsidePeriod) {
            return ScreeningResult.failure("OUT_OF_PERIOD");
        }

        boolean sameHall = replacing && original.hallId() == edit.hallId();
        boolean unchanged = sameHall && start.equals(original.start());
        if (unchanged) {
            // 위치가 그대로면 회차 번호와 그 번호에 연결된 임시 좌석 확보를 유지함
            return ScreeningResult.saved(original.screeningId());
        }
        var end = start.plusMinutes(dao.minutes(connection, movieId));
        boolean overflow = end.getYear() > 9999;
        if (overflow) {
            return ScreeningResult.failure("INVALID_INPUT");
        }

        // 수정할 원본만 제외하고 전날부터 이어진 회차까지 검사함
        long originalId = replacing ? original.screeningId() : 0;
        var overlaps = dao.conflicts(connection, edit.hallId(), originalId, start, end);
        boolean blocked = !overlaps.isEmpty();
        if (blocked) {
            return ScreeningResult.conflict(overlaps);
        }

        if (replacing) {
            boolean removed = dao.archive(connection, originalId);
            if (!removed) {
                return ScreeningResult.failure("ALREADY_STARTED");
            }
        }
        long newId = dao.insert(connection, movieId, edit.hallId(), start);
        boolean created = newId > 0;
        return created ? ScreeningResult.saved(newId) : ScreeningResult.failure("ALREADY_STARTED");
    }
}
