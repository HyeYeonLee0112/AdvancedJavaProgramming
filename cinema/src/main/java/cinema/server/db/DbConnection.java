package cinema.server.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

// 서버가 사용할 MySQL 연결을 만들고 오류가 발생한 연결의 복구를 지원함
public final class DbConnection {
    private DbConnection() {
    }

    // 서버 환경 변수로 지정된 DB에 새 연결을 생성함
    public static Connection open() throws SQLException {
        return DriverManager.getConnection(
                requiredEnv("CINEMA_DB_URL"),
                requiredEnv("CINEMA_DB_USER"),
                requiredEnv("CINEMA_DB_PASSWORD"));
    }

    // 처음 발생한 예외를 유지하고 변경을 취소하는 중 생긴 오류를 함께 기록함
    public static void rollbackAfterFailure(Connection connection, Exception failure) {
        try {
            connection.rollback();
        } catch (SQLException rollbackError) {
            failure.addSuppressed(rollbackError);
        }
    }

    // 연결 설정이 비어 있으면 어떤 값이 누락됐는지 안내함
    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("환경 변수 " + name + "을 설정해 주세요.");
        }
        return value;
    }
}
