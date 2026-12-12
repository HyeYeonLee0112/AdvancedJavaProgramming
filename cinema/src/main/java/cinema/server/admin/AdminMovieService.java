package cinema.server.admin;

import cinema.dto.admin.AdminMovieErrorCode;
import cinema.dto.admin.AdminMovieListResult;
import cinema.dto.admin.AdminMovieSaveResult;
import cinema.dto.admin.AdminMovieSummary;
import cinema.dto.admin.AdminMovieSummary.MovieStatus;
import cinema.dto.admin.RegisterMovieRequest;
import cinema.dto.admin.ScreeningConflict;
import cinema.server.auth.AuthService;
import cinema.server.db.TransactionManager;
import cinema.server.movie.MovieService;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

// 관리자 권한과 상영 기간을 확인하고 저장 여부와 응답, 캐시 갱신을 결정함
public final class AdminMovieService {
    private final AuthService auth;
    private final MovieService movies;
    private final AdminMovieDao dao = new AdminMovieDao();

    // 서버가 로그인과 고객 조회에 사용하는 두 서비스를 전달받아 공유함
    public AdminMovieService(AuthService auth, MovieService movies) {
        this.auth = auth;
        this.movies = movies;
    }

    // 토큰이 유효해도 현재 권한을 다시 읽고 거절 사유를 영화 관리 오류로 변환함
    private AdminMovieErrorCode checkAdmin(String token) {
        var denied = auth.requireAdmin(token);
        boolean allowed = denied.isEmpty();
        if (allowed) {
            return null;
        }
        return switch (denied.orElseThrow()) {
            case ACCESS_DENIED -> AdminMovieErrorCode.ACCESS_DENIED;
            case SESSION_EXPIRED -> AdminMovieErrorCode.SESSION_EXPIRED;
            default -> AdminMovieErrorCode.SERVER_ERROR;
        };
    }

    // 조회한 각 행에 상영 상태를 붙여 관리자 목록을 구성함
    AdminMovieListResult listMovies(String token) {
        var error = checkAdmin(token);
        boolean denied = error != null;
        if (denied) {
            return AdminMovieListResult.failure(error);
        }
        try {
            List<AdminMovieSummary> results = new ArrayList<>();
            for (var row : dao.listMovies()) {
                results.add(new AdminMovieSummary(row.movieId(), row.title(),
                        row.genre(), row.rating(), row.runtimeMinutes(),
                        row.releaseDate(), row.endDate(), statusOf(row)));
            }
            return AdminMovieListResult.success(results);
        } catch (SQLException | IllegalStateException failure) {
            return AdminMovieListResult.failure(AdminMovieErrorCode.SERVER_ERROR);
        }
    }

    // 예정된 종영일이 지나도 관리자가 직접 중지한 영화는 날짜 연장으로 재개되지 않아 우선 구분함
    private MovieStatus statusOf(AdminMovieDao.MovieRow row) {
        boolean suspended = !row.enabled();
        if (suspended) {
            return MovieStatus.SUSPENDED;
        }
        boolean expired = row.endDate() != null && row.endDate().isBefore(row.today());
        if (expired) {
            return MovieStatus.ENDED;
        }
        boolean upcoming = row.releaseDate().isAfter(row.today());
        return upcoming ? MovieStatus.UPCOMING : MovieStatus.SHOWING;
    }

    // 올바른 등록 요청에서 새 영화 번호가 생성되면 저장을 확정함
    AdminMovieSaveResult registerMovie(String token, RegisterMovieRequest request) {
        var error = checkAdmin(token);
        boolean denied = error != null;
        if (denied) {
            return AdminMovieSaveResult.failure(error);
        }
        boolean invalid = request == null || !request.isValid();
        if (invalid) {
            return AdminMovieSaveResult.failure(AdminMovieErrorCode.INVALID_INPUT);
        }
        try (var transaction = TransactionManager.begin()) {
            long movieId = dao.insert(transaction.connection(), request);
            boolean created = movieId > 0;
            transaction.finish(created);
            if (!created) {
                return AdminMovieSaveResult.failure(AdminMovieErrorCode.SERVER_ERROR);
            }
            movies.invalidateMovie(movieId);
            return AdminMovieSaveResult.success(movieId);
        } catch (SQLException | IllegalStateException failure) {
            return AdminMovieSaveResult.failure(AdminMovieErrorCode.SERVER_ERROR);
        }
    }

    // 날짜를 비우면 마지막 상영일 미정으로 변경함
    AdminMovieSaveResult updateEndDate(String token, long movieId, LocalDate endDate) {
        return change(token, movieId, endDate, false);
    }

    // 날짜를 유지하고 판매 스위치를 끄도록 요청함
    AdminMovieSaveResult retireMovie(String token, long movieId) {
        return change(token, movieId, null, true);
    }

    // 두 변경 경로에서 권한 확인과 저장 절차를 공유함
    private AdminMovieSaveResult change(String token, long movieId, LocalDate endDate, boolean retire) {
        var error = checkAdmin(token);
        boolean denied = error != null;
        if (denied) {
            return AdminMovieSaveResult.failure(error);
        }
        boolean invalidId = movieId <= 0;
        if (invalidId) {
            return AdminMovieSaveResult.failure(AdminMovieErrorCode.INVALID_INPUT);
        }
        try (var transaction = TransactionManager.begin()) {
            var result = changeLocked(transaction.connection(), movieId, endDate, retire);
            boolean saved = result.success();
            transaction.finish(saved);
            if (saved) {
                movies.invalidateMovie(movieId);
            }
            return result;
        } catch (SQLException | IllegalStateException failure) {
            return AdminMovieSaveResult.failure(AdminMovieErrorCode.SERVER_ERROR);
        }
    }

    // 잠근 영화의 현재 일정으로 변경 가능 여부를 확인하고 같은 연결로 저장함
    private AdminMovieSaveResult changeLocked(
            Connection connection, long movieId, LocalDate endDate, boolean retire
    ) throws SQLException {
        // 상영 기간을 수정하기 전에 같은 영화의 다른 변경이 끝난 뒤 현재 값을 검사함
        var old = dao.lockMovie(connection, movieId);
        boolean missing = old == null;
        if (missing) {
            return AdminMovieSaveResult.failure(AdminMovieErrorCode.MOVIE_NOT_FOUND);
        }
        boolean invalid = endDate != null && endDate.isBefore(old.releaseDate());
        if (invalid) {
            return AdminMovieSaveResult.failure(AdminMovieErrorCode.INVALID_INPUT);
        }
        LocalDate nextEnd = retire ? old.endDate() : endDate;
        boolean enabled = old.enabled() && !retire;
        boolean unchanged = enabled == old.enabled() && Objects.equals(nextEnd, old.endDate());
        if (unchanged) {
            // 동일한 값 재저장 시 DB가 변경 건수 0을 돌려줘도 이미 원하는 상태이므로 성공으로 처리함
            return AdminMovieSaveResult.success(movieId);
        }
        // 미정이던 종영일을 처음 지정할 때도 이미 판매된 회차가 제외될 수 있어 검사함
        boolean shortened = endDate != null && (old.endDate() == null || endDate.isBefore(old.endDate()));
        boolean needsCheck = retire || shortened;
        if (needsCheck) {
            dao.lockScreenings(connection, movieId);
            List<ScreeningConflict> conflicts = new ArrayList<>();
            for (var row : dao.findConflicts(connection, movieId, endDate, retire)) {
                conflicts.add(new ScreeningConflict(row.showtimeId(), row.startsAt(), row.auditoriumName()));
            }
            boolean blocked = !conflicts.isEmpty();
            if (blocked) {
                return AdminMovieSaveResult.blocked(conflicts);
            }
        }
        int count = dao.update(connection, movieId, nextEnd, enabled);
        boolean saved = count == 1;
        return saved ? AdminMovieSaveResult.success(movieId)
                : AdminMovieSaveResult.failure(AdminMovieErrorCode.SERVER_ERROR);
    }
}
