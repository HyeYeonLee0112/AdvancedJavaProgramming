package cinema.dto.movie;

import java.time.LocalDateTime;

// 회차 목록과 선택 내역에 표시할 회차 한 건의 정보를 담음
// showtimeId는 screenings.screening_id이며 좌석 화면에서 고른 회차를 조회할 때 사용함
// movieId는 movies.id이며 영화 정보 버튼에서 기존 영화 상세를 조회할 때 사용함
// endsAt은 자정을 넘겨 상영이 끝나는 경우 다음 날 날짜까지 포함함
// totalSeats는 상영관 전체 좌석 수, remainingSeats는 확정 좌석과 유효한 확보 좌석을 뺀 잔여석 수를 뜻함
public record ShowtimeSummary(
        long showtimeId, long movieId, String title, String auditoriumName,
        LocalDateTime startsAt, LocalDateTime endsAt,
        int totalSeats, int remainingSeats, ShowtimeStatus status
) {
}
