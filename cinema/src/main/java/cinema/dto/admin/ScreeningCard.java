package cinema.dto.admin;

import java.time.LocalDateTime;

// 관리자 시간표와 편성 시간이 겹친 회차 안내에 필요한 영화·상영관·시간 정보를 전달함
public record ScreeningCard(
        long screeningId, long movieId, String title,
        long hallId, String hallName, LocalDateTime start, LocalDateTime end,
        boolean started, boolean booked
) {
    // 이미 시작했거나 확정 예매가 있는 회차는 편집할 수 없도록 판단함
    public boolean editable() {
        return !started && !booked;
    }

    // 자정을 넘겨 끝나는 회차의 종료 시각에 익일 표시가 필요한지 확인함
    public boolean overnight() {
        return end.toLocalDate().isAfter(start.toLocalDate());
    }
}
