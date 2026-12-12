package cinema.server.db;

import java.sql.Connection;
import java.sql.SQLException;

// 한 작업의 DB 연결을 관리하고 서비스가 판단한 성공 여부에 따라 변경을 확정하거나 복구함
public final class TransactionManager implements AutoCloseable {
    private final Connection connection;
    private boolean finished;

    private TransactionManager(Connection connection) {
        this.connection = connection;
    }

    // 작업마다 새 연결을 열고 각 SQL이 따로 저장되지 않도록 설정함
    public static TransactionManager begin() throws SQLException {
        Connection connection = DbConnection.open();
        try {
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            connection.setAutoCommit(false);
            return new TransactionManager(connection);
        } catch (SQLException | RuntimeException error) {
            // 설정 단계에서 실패하면 호출자에게 연결이 전달되지 않으므로 여기서 닫음
            try {
                connection.close();
            } catch (SQLException closeError) {
                error.addSuppressed(closeError);
            }
            throw error;
        }
    }

    // 서비스가 같은 작업의 모든 DAO에 전달할 연결을 반환함
    public Connection connection() {
        return connection;
    }

    // 서비스가 성공을 확인한 경우에만 저장하고 거절된 작업은 되돌림
    public void finish(boolean success) throws SQLException {
        if (finished) {
            throw new IllegalStateException("이미 종료한 트랜잭션입니다.");
        }
        if (success) {
            connection.commit();
        } else {
            connection.rollback();
        }
        finished = true;
    }

    // 업무 도중 예외가 나거나 finish 호출이 빠져도 미완료 작업을 복구한 뒤 연결을 닫음
    @Override
    public void close() throws SQLException {
        try (connection) {
            if (!finished) {
                finished = true;
                connection.rollback();
            }
        }
    }
}
