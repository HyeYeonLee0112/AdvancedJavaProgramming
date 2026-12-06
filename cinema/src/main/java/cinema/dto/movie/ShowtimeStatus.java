package cinema.dto.movie;

// 빠른예매 목록에서 회차별로 좌석 선택을 열 수 있는지 나타냄
public enum ShowtimeStatus {
    AVAILABLE, // 상영 시작 전이며 남은 좌석을 선택할 수 있음을 나타냄
    CLOSED,    // 상영이 이미 시작되어 좌석 선택을 마감했음을 나타냄
    SOLD_OUT   // 상영 시작 전이지만 남은 좌석이 없어 선택할 수 없음을 나타냄
}
