package cinema.server.admin;

import cinema.dto.admin.RegisterMovieRequest;
import cinema.server.db.DbConnection;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

// 관리자 영화 SQL을 실행하고 DB에서 읽은 값과 변경 건수만 서비스에 전달함
final class AdminMovieDao {
    // 관리자 카드에 표시할 영화 정보와 상영 상태를 계산할 DB 날짜를 전달함
    record MovieRow(long movieId, String title, String genre, String rating, int runtimeMinutes,
                    LocalDate releaseDate, LocalDate endDate, boolean enabled, LocalDate today) {}

    // 잠금 후 조회한 현재 판매 기간과 판매 허용 여부를 전달함
    record PeriodRow(LocalDate releaseDate, LocalDate endDate, boolean enabled) {}

    // 확정 표가 남은 회차의 조회 결과를 전달함
    record ConflictRow(long showtimeId, LocalDateTime startsAt, String auditoriumName) {}

    // 개봉 예정과 종영 영화까지 전부 조회함
    List<MovieRow> listMovies() throws SQLException {
        // 고객 상세 조회가 불가능한 개봉 예정작과 종영작도 카드에 표시할 정보를 한 번에 조회함
        String sql = """
                SELECT id, title, genre, rating, runtime_minutes,
                       release_date, end_date, is_showing, CURRENT_DATE AS today
                FROM movies
                ORDER BY id
                """;
        try (var connection = DbConnection.open();
             var statement = connection.prepareStatement(sql);
             var resultSet = statement.executeQuery()) {
            List<MovieRow> rows = new ArrayList<>();
            while (resultSet.next()) {
                rows.add(new MovieRow(resultSet.getLong("id"), resultSet.getString("title"),
                        resultSet.getString("genre"), resultSet.getString("rating"),
                        resultSet.getInt("runtime_minutes"),
                        resultSet.getObject("release_date", LocalDate.class),
                        resultSet.getObject("end_date", LocalDate.class), resultSet.getBoolean("is_showing"),
                        resultSet.getObject("today", LocalDate.class)));
            }
            return rows;
        }
    }

    // 서비스가 전달한 연결에 한 편을 추가하고 생성된 영화 번호를 반환함
    long insert(Connection connection, RegisterMovieRequest request) throws SQLException {
        // 화면에 없는 별칭과 포스터 등은 DB 기본값을 사용함
        String sql = """
                INSERT INTO movies (
                    title, genre, rating, runtime_minutes, release_date, end_date, synopsis
                )
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;
        try (var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, request.title());
            statement.setString(2, request.genre());
            statement.setString(3, request.rating());
            statement.setInt(4, request.runtimeMinutes());
            statement.setObject(5, request.releaseDate());
            statement.setObject(6, request.endDate(), Types.DATE);
            statement.setString(7, request.synopsis());
            int count = statement.executeUpdate();
            try (var keys = statement.getGeneratedKeys()) {
                boolean missingKey = count != 1 || !keys.next();
                if (missingKey) {
                    throw new SQLException("영화 등록 결과를 확인할 수 없습니다.");
                }
                return keys.getLong(1);
            }
        }
    }

    // 다른 관리자가 앞서 저장한 날짜까지 반영해 검사함
    PeriodRow lockMovie(Connection connection, long movieId) throws SQLException {
        // 같은 영화의 두 변경을 순서대로 실행함
        String sql = """
                SELECT release_date, end_date, is_showing
                FROM movies
                WHERE id = ?
                FOR UPDATE
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, movieId);
            try (var resultSet = statement.executeQuery()) {
                boolean found = resultSet.next();
                if (!found) {
                    return null;
                }
                return new PeriodRow(resultSet.getObject(1, LocalDate.class),
                        resultSet.getObject(2, LocalDate.class), resultSet.getBoolean(3));
            }
        }
    }

    // 예매 확정과 같은 회차 행을 잠가 먼저 시작한 작업의 저장이 끝난 후 검사함
    void lockScreenings(Connection connection, long movieId) throws SQLException {
        // 현재 편성된 회차만 번호 순으로 잠가 검사와 저장 사이의 예매를 방지함
        String sql = """
                SELECT screening_id
                FROM screenings
                WHERE movie_id = ?
                  AND removed_at IS NULL
                ORDER BY screening_id
                FOR UPDATE
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, movieId);
            try (var resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    // 결과를 끝까지 읽어 대상 회차 전체의 잠금을 확보함
                }
            }
        }
    }

    // 회차 잠금을 받은 뒤 최신 확정 예매와 실제 종료 시각을 검사함
    List<ConflictRow> findConflicts(
            Connection connection, long movieId, LocalDate endDate, boolean retire
    ) throws SQLException {
        // 이전 편성은 제외하고 확정 예매가 여러 건이어도 현재 회차를 한 번만 반환함
        String sql = """
                SELECT s.screening_id, s.starts_at, a.name
                FROM screenings s
                JOIN movies m ON m.id = s.movie_id
                JOIN auditoriums a ON a.auditorium_id = s.auditorium_id
                WHERE s.movie_id = ?
                  AND s.removed_at IS NULL
                  AND (? = TRUE OR DATE(s.starts_at) > ?)
                  AND TIMESTAMPADD(MINUTE, m.runtime_minutes, s.starts_at)
                      > CURRENT_TIMESTAMP
                  AND EXISTS (
                      SELECT 1
                      FROM bookings b
                      WHERE b.screening_id = s.screening_id
                        AND b.status = 'ACTIVE'
                  )
                ORDER BY s.starts_at, s.screening_id
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, movieId);
            statement.setBoolean(2, retire);
            statement.setObject(3, endDate, Types.DATE);
            List<ConflictRow> rows = new ArrayList<>();
            try (var resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    rows.add(new ConflictRow(resultSet.getLong(1),
                            resultSet.getObject(2, LocalDateTime.class), resultSet.getString(3)));
                }
            }
            return rows;
        }
    }

    // 서비스가 정한 종영일과 판매 상태를 같은 영화에 반영함
    int update(Connection connection, long movieId, LocalDate endDate, boolean enabled) throws SQLException {
        // 즉시 종영해도 영화와 예매 기록은 유지함
        String sql = """
                UPDATE movies
                SET end_date = ?, is_showing = ?
                WHERE id = ?
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setObject(1, endDate, Types.DATE);
            statement.setBoolean(2, enabled);
            statement.setLong(3, movieId);
            return statement.executeUpdate();
        }
    }
}
