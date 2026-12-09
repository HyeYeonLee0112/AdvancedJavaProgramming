package cinema.dto.movie;

// 좌석 조회 시점에 각 좌석을 선택할 수 있는지 나타냄
public enum SeatStatus {
    AVAILABLE, // 점유가 없거나 임시 확보가 만료되어 선택할 수 있음을 나타냄
    HELD,      // 만료 전 임시 확보가 있어 선택할 수 없음을 나타냄
    CONFIRMED  // 예매가 확정되어 선택할 수 없음을 나타냄
}
