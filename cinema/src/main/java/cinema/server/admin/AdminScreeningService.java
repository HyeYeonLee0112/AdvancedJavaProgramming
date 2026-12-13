package cinema.server.admin;

import cinema.dto.admin.AdminErrorCode;
import cinema.dto.admin.ScreeningCard;
import cinema.dto.admin.ScreeningEdit;
import cinema.dto.admin.ScreeningEdit.Mode;
import cinema.dto.admin.ScreeningResult;
import cinema.server.auth.AuthService;
import cinema.server.db.DbConnection;
import cinema.server.db.TransactionManager;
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
            return ScreeningResult.failure(denied.orElseThrow());
        }
        boolean invalidDate = !validDay(date);
        if (invalidDate) {
            return ScreeningResult.failure(AdminErrorCode.INVALID_INPUT);
        }

        try (var connection = DbConnection.open()) {
            return ScreeningResult.listed(dao.halls(connection), dao.day(connection, date));
        } catch (SQLException | IllegalStateException error) {
            return ScreeningResult.failure(AdminErrorCode.SERVER_ERROR);
        }
    }

    // 편집 값이 누락된 수정 요청을 삭제로 처리하지 않도록 요청 종류를 구분함
    enum Action {
        CREATE, // 영화 번호를 받아 새 회차를 추가함
        UPDATE, // 기존 회차의 영화는 유지하고 관이나 시작 일시를 변경함
        DELETE  // 기존 회차를 편성에서 제외함
    }

    // 추가는 영화 번호를, 수정과 삭제는 회차 번호를 받아 한 작업으로 처리함
    ScreeningResult save(String token, Action action, long id, ScreeningEdit edit) {
        var denied = auth.requireAdmin(token);
        boolean rejected = denied.isPresent();
        if (rejected) {
            return ScreeningResult.failure(denied.orElseThrow());
        }

        // 편성 변경을 시작하기 전에 요청 종류에 맞는 입력인지 확인함
        boolean invalidRequest = action == null || id <= 0;
        if (invalidRequest) {
            return ScreeningResult.failure(AdminErrorCode.INVALID_INPUT);
        }
        boolean needsEdit = action != Action.DELETE;
        if (needsEdit) {
            boolean invalidEdit = edit == null || !edit.valid();
            if (invalidEdit) {
                return ScreeningResult.failure(AdminErrorCode.INVALID_INPUT);
            }
            boolean invalidDate = !validDay(edit.start().toLocalDate());
            boolean creatingByDrag = action == Action.CREATE && edit.mode() != Mode.FORM;
            boolean invalidPlacement = invalidDate || creatingByDrag;
            if (invalidPlacement) {
                return ScreeningResult.failure(AdminErrorCode.INVALID_INPUT);
            }
        }

        // 새 회차 등록이 실패하면 원본을 편성에서 제외한 작업도 함께 되돌림
        try (var transaction = TransactionManager.begin()) {
            var result = change(transaction.connection(), action, id, edit);
            transaction.finish(result.success());
            return result;
        } catch (SQLException | IllegalStateException error) {
            return ScreeningResult.failure(AdminErrorCode.SERVER_ERROR);
        }
    }

    // 영화와 상영관을 잠근 뒤 원본 회차의 최신 상태로 수정·삭제 가능 여부를 확인함
    private ScreeningResult change(
            Connection connection, Action action, long id, ScreeningEdit edit
    ) throws SQLException {
        boolean creating = action == Action.CREATE;
        boolean deleting = action == Action.DELETE;
        ScreeningCard original = creating ? null : dao.find(connection, id);
        boolean missing = !creating && original == null;
        if (missing) {
            return ScreeningResult.failure(AdminErrorCode.SCREENING_NOT_FOUND);
        }

        // 종영일 변경과 편성이 같은 영화의 상영 기간을 기준으로 처리되도록 영화부터 잠금 처리함
        long movieId = creating ? id : original.movieId();
        var period = movies.lockMovie(connection, movieId);
        boolean movieMissing = period == null;
        if (movieMissing) {
            return ScreeningResult.failure(AdminErrorCode.MOVIE_NOT_FOUND);
        }

        // 두 관리자가 서로 반대 방향으로 관을 옮겨도 항상 작은 관 번호부터 잠금 처리함
        long targetHall = deleting ? original.hallId() : edit.hallId();
        long sourceHall = creating ? targetHall : original.hallId();
        boolean firstLocked = dao.lockHall(connection, Math.min(sourceHall, targetHall));
        if (!firstLocked) {
            return ScreeningResult.failure(AdminErrorCode.HALL_NOT_FOUND);
        }
        boolean movingBetweenHalls = sourceHall != targetHall;
        if (movingBetweenHalls) {
            boolean secondLocked = dao.lockHall(connection, Math.max(sourceHall, targetHall));
            if (!secondLocked) {
                return ScreeningResult.failure(AdminErrorCode.HALL_NOT_FOUND);
            }
        }

        if (!creating) {
            boolean current = dao.lockCurrent(connection, id);
            if (!current) {
                return ScreeningResult.failure(AdminErrorCode.SCREENING_NOT_FOUND);
            }
            // 잠금을 기다리는 사이에 예매가 확정되거나 상영이 시작됐는지 다시 확인함
            original = dao.find(connection, id);
            boolean noLongerCurrent = original == null;
            if (noLongerCurrent) {
                return ScreeningResult.failure(AdminErrorCode.SCREENING_NOT_FOUND);
            }
            boolean started = original.started();
            if (started) {
                return ScreeningResult.failure(AdminErrorCode.ALREADY_STARTED);
            }
            boolean booked = original.booked();
            if (booked) {
                return ScreeningResult.failure(AdminErrorCode.ACTIVE_BOOKINGS);
            }
            if (deleting) {
                // 종영일 단축으로 기간을 벗어난 미래 회차도 관리자가 정리할 수 있도록 처리함
                boolean removed = dao.archive(connection, id);
                return removed ? ScreeningResult.saved(id) : ScreeningResult.failure(AdminErrorCode.ALREADY_STARTED);
            }
        }
        return place(connection, movieId, period, original, edit);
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
            return ScreeningResult.failure(AdminErrorCode.INVALID_MOVE);
        }
        var start = edit.start();
        boolean past = !start.isAfter(dao.now(connection));
        if (past) {
            return ScreeningResult.failure(AdminErrorCode.ALREADY_STARTED);
        }

        // 종영일 밤에 시작해서 자정을 넘기는 회차도 시작일 기준으로 편성을 허용함
        var day = start.toLocalDate();
        boolean beforeRelease = day.isBefore(period.releaseDate());
        boolean afterEnd = period.endDate() != null && day.isAfter(period.endDate());
        boolean outsidePeriod = !period.enabled() || beforeRelease || afterEnd;
        if (outsidePeriod) {
            return ScreeningResult.failure(AdminErrorCode.OUT_OF_PERIOD);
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
            return ScreeningResult.failure(AdminErrorCode.INVALID_INPUT);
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
                return ScreeningResult.failure(AdminErrorCode.ALREADY_STARTED);
            }
        }
        long newId = dao.insert(connection, movieId, edit.hallId(), start);
        boolean created = newId > 0;
        return created ? ScreeningResult.saved(newId) : ScreeningResult.failure(AdminErrorCode.ALREADY_STARTED);
    }
}
