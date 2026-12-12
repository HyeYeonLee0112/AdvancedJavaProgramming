package cinema.server.booking;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;

// 좌석 확보와 예매 확정 SQL에서 좌석 번호 개수에 맞춰 입력 자리를 만들고 값을 연결함
final class SeatSql {
    private SeatSql() {}

    // 요청한 좌석 수만큼 SQL 바인딩 자리를 생성함
    static String placeholders(List<Long> seats) {
        return String.join(", ", Collections.nCopies(seats.size(), "?"));
    }

    // 좌석 번호를 문자열 붙이기 없이 각 입력 자리에 설정함
    static void bindSeatIds(PreparedStatement statement, int start, List<Long> seats) throws SQLException {
        for (int index = 0; index < seats.size(); index++) {
            statement.setLong(start + index, seats.get(index));
        }
    }
}
