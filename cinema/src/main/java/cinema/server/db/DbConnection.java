package cinema.server.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

// 서버 환경 변수에 지정한 MySQL 연결을 생성함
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

    // 연결 설정이 비어 있으면 어떤 값이 누락됐는지 안내함
    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("환경 변수 " + name + "을 설정해 주세요.");
        }
        return value;
    }
}
