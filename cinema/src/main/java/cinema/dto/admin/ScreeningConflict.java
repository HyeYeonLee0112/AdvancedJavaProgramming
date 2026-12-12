package cinema.dto.admin;

import java.time.LocalDateTime;

// 확정 예매가 남아 종영을 막는 회차의 번호, 시작 시각과 상영관 이름을 전달함
public record ScreeningConflict(long showtimeId, LocalDateTime startsAt, String auditoriumName) {}
