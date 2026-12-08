package cinema.dto.movie;

import java.util.List;

// 상영관 좌석 배치와 점유 상태 또는 조회 실패 이유를 전달함
public record SeatMapResult(boolean success, List<SeatInfo> seats, SeatMapErrorCode errorCode) {
    // 좌석 목록을 복사하고 성공 여부와 오류 코드가 서로 맞는지 확인함
    public SeatMapResult {
        seats = List.copyOf(seats);
        boolean invalidResult = success ? seats.isEmpty() || errorCode != null : errorCode == null || !seats.isEmpty();
        if (invalidResult) {
            throw new IllegalArgumentException("좌석 목록과 오류 코드가 조회 결과에 맞지 않습니다.");
        }
    }

    // 조회 실패 이유를 빈 좌석 목록과 함께 반환함
    public static SeatMapResult failure(SeatMapErrorCode errorCode) {
        return new SeatMapResult(false, List.of(), errorCode);
    }
}
