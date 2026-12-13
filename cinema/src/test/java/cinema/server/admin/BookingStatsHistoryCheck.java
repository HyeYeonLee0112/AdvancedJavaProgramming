package cinema.server.admin;

import cinema.dto.admin.BookingStatsResult.Counts;
import cinema.server.db.DbConnection;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

// 현재 연결에서만 보이는 임시 테이블로 심야 회차의 종료 시각과 종영일 변경 전후 집계를 검사함
public final class BookingStatsHistoryCheck {
    // 실제 영화와 예매는 변경하지 않고 연결을 닫을 때 임시 테이블과 시각 설정을 함께 해제함
    public static void main(String[] args) throws SQLException {
        try (var connection = DbConnection.open();
             var statement = connection.createStatement()) {
            prepareHistory(statement);
            // 자정을 넘긴 회차가 끝나기 1초 전에는 확정 예매만 집계함
            statement.execute("SET timestamp = UNIX_TIMESTAMP('2026-12-21 00:59:59')");
            checkCounts(connection, 0, "종료 1초 전");
            // 종료 정각부터 취소된 예매를 제외한 12명을 집계함
            statement.execute("SET timestamp = UNIX_TIMESTAMP('2026-12-21 01:00:00')");
            checkCounts(connection, 12, "종료 정각");
            // 마지막 상영일이 회차 시작일보다 앞서도록 임시 영화의 종영일을 변경함
            statement.executeUpdate("UPDATE movies SET end_date = '2026-12-19' WHERE id = 1");
            checkCounts(connection, 12, "종영일 단축 후");
        }
    }

    // 종영일 밤 11시에 시작하는 두 시간짜리 회차와 확정 두 건, 취소 한 건을 준비함
    private static void prepareHistory(Statement statement) throws SQLException {
        // 운영 테이블 대신 이 연결에서만 조회할 영화와 상영 기간을 생성함
        statement.execute("""
                CREATE TEMPORARY TABLE movies AS
                SELECT 1 AS id, '심야 영화' AS title, 120 AS runtime_minutes,
                       DATE '2026-12-01' AS release_date, DATE '2026-12-20' AS end_date
                """);
        // 종영일에 시작해 다음 날 오전 1시에 끝나는 회차를 생성함
        statement.execute("""
                CREATE TEMPORARY TABLE screenings AS
                SELECT 1 AS screening_id, 1 AS movie_id, TIMESTAMP '2026-12-20 23:00:00' AS starts_at
                """);
        // 관람 유형별 인원을 합산하되 취소된 예매 인원은 제외하는지 확인함
        statement.execute("""
                CREATE TEMPORARY TABLE bookings AS
                SELECT 1 AS screening_id, 'ACTIVE' AS status, 3 AS general_count,
                       1 AS youth_count, 1 AS senior_count, 1 AS preferential_count
                UNION ALL SELECT 1, 'ACTIVE', 6, 0, 0, 0
                UNION ALL SELECT 1, 'CANCELLED', 2, 0, 0, 0
                """);
    }

    // 누적 관객 수와 별개로 확정 건수·인원과 취소 건수도 그대로 유지되는지 확인함
    private static void checkCounts(Connection connection, long audience, String step) throws SQLException {
        var expected = new Counts(audience, 2, 12, 1);
        var actual = new BookingStatsDao().list(connection).get(0).counts();
        boolean mismatch = !expected.equals(actual);
        if (mismatch) {
            throw new AssertionError(step + " 예상 " + expected + " 실제 " + actual);
        }
        System.out.println("PASS " + step + " " + actual);
    }
}
