package cinema.server.auth;

import cinema.server.db.DbConnection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;

// MySQL에 회원 정보를 저장하고 비밀번호 검증에 필요한 정보와 현재 관리자 권한을 조회함.
public class MemberDao {

    // SELECT로 읽은 회원 한 행을 담고 record가 제공하는 id(), hash() 등으로 각 값을 조회함.
    record Member(
            long id,
            String displayName,
            byte[] salt,
            byte[] hash,
            int iterations,
            boolean admin) {}

    // 회원 정보를 저장하고 MySQL이 생성한 회원 번호를 반환함.
    long insert(String email, String name, byte[] salt, byte[] hash, int iterations)
            throws SQLException {

        // SQL의 VALUES에는 ?를 두고 실제 값은 PreparedStatement를 만들고 나서 지정함.
        String sql = """
                INSERT INTO members
                    (email, display_name, password_salt, password_hash, password_iterations)
                VALUES (?, ?, ?, ?, ?)
                """;

        // try 블록이 끝날 때 DB 자원을 닫고, INSERT가 생성할 회원 번호를 읽을 수 있도록 요청함.
        try (var connection = DbConnection.open();
             var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            // SQL에서 ?가 나온 순서대로 1번부터 값을 지정함.
            statement.setString(1, email);
            statement.setString(2, name);
            statement.setBytes(3, salt);
            statement.setBytes(4, hash);
            statement.setInt(5, iterations);

            // INSERT를 실행해 회원 정보를 저장함.
            statement.executeUpdate();

            // INSERT로 생성된 회원 번호는 getGeneratedKeys()에서 조회함.
            try (var keys = statement.getGeneratedKeys()) {
                // next()로 첫 결과 행에 이동하고, 행이 없으면 예외로 알림.
                boolean isGeneratedMemberIdMissing = !keys.next();
                if (isGeneratedMemberIdMissing) {
                    throw new SQLException("회원 번호를 읽지 못했습니다.");
                }
                return keys.getLong(1);
            }
        }

    }

    // 회원을 찾으면 Member를 담아 반환하고, 결과가 없으면 빈 Optional을 반환함.
    // DB 조회 중 발생한 오류는 예외로 전달함.
    Optional<Member> findByEmail(String email) throws SQLException {
        // 로그인에 필요한 정보와 DB에 기록된 관리자 여부를 함께 조회함.
        String sql = """
                SELECT id, display_name, password_salt, password_hash, password_iterations,
                       member_role = 'ADMIN' AS is_admin
                FROM members
                WHERE email = ?
                """;

        try (var connection = DbConnection.open();
             var statement = connection.prepareStatement(sql)) {
            statement.setString(1, email);

            // executeQuery()로 SELECT 결과를 받고 next()로 첫 행이 있는지 확인함.
            try (var rows = statement.executeQuery()) {
                boolean isMemberRowMissing = !rows.next();
                if (isMemberRowMissing) {
                    return Optional.empty();
                }

                // 현재 읽고 있는 행에서 열 이름으로 각 값을 꺼냄.
                long id = rows.getLong("id");
                String name = rows.getString("display_name");
                byte[] salt = rows.getBytes("password_salt");
                byte[] hash = rows.getBytes("password_hash");
                int iterations = rows.getInt("password_iterations");
                boolean admin = rows.getBoolean("is_admin");

                // 비밀번호 검증 정보와 관리자 여부를 인증 서비스에 반환함.
                Member member = new Member(id, name, salt, hash, iterations, admin);
                return Optional.of(member);
            }
        }
    }

    // 세션의 회원 번호로 현재 관리자 권한을 확인함.
    boolean hasAdminRole(long memberId) throws SQLException {
        // 회원이 현재 관리자일 때만 결과가 나오도록 조회함.
        String sql = """
                SELECT 1
                FROM members
                WHERE id = ?
                  AND member_role = 'ADMIN'
                """;

        try (var connection = DbConnection.open();
             var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, memberId);
            try (var rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }
}
