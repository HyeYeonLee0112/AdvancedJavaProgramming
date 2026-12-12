package cinema.server.admin;

import cinema.server.db.DbConnection;
import java.sql.SQLException;
import java.time.LocalDateTime;

// BookingSocketCheck에서 결제한 23시 회차로 종영을 막는 기준이 실제 상영 종료 시각인지 확인함
public final class AdminMovieTimeCheck {
    private AdminMovieTimeCheck() {}

    // 이 검사에만 쓰는 DB 연결의 기준 시각을 바꾸며 다른 연결과 시스템 시각은 그대로 유지함
    public static void checkMidnight(long movieId, long showtimeId, LocalDateTime startsAt) throws SQLException {
        var dao = new AdminMovieDao();
        // 120분 영화가 시작된 지 90분일 때와 종료되는 순간을 기다리지 않고 재현함
        String clock = "SET SESSION timestamp = UNIX_TIMESTAMP(?)";
        try (var connection = DbConnection.open(); var statement = connection.prepareStatement(clock)) {
            statement.setObject(1, startsAt.plusMinutes(90));
            statement.executeUpdate();
            var active = dao.findConflicts(connection, movieId, null, true);
            boolean oneShow = active.size() == 1 && active.getFirst().showtimeId() == showtimeId;
            if (!oneShow) {
                throw new AssertionError("익일 00시 30분에는 상영 중인 회차의 확정 표가 종영을 막아야 합니다.");
            }

            statement.setObject(1, startsAt.plusMinutes(120));
            statement.executeUpdate();
            boolean finished = dao.findConflicts(connection, movieId, null, true).isEmpty();
            if (!finished) {
                throw new AssertionError("익일 01시에 끝난 회차는 종영을 막지 않아야 합니다.");
            }
        }
        System.out.println("PASS S13 심야 회차의 상영 중·종료 시각별 종영 제한");
    }
}
