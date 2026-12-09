package cinema.dto.movie;

// 좌석의 DB 번호, 배치 위치와 현재 점유 상태를 화면에 전달함
public record SeatInfo(long seatId, String row, int number, SeatStatus status) {
    // 화면에서 쓰는 좌석 이름을 행과 열 번호로 조합함
    public String seatName() {
        return row + number;
    }

    // 현재 선택할 수 있는 좌석인지 반환함
    public boolean available() {
        return status == SeatStatus.AVAILABLE;
    }
}
