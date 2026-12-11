package cinema.dto.booking;

import java.time.LocalDateTime;
import java.util.List;

// 확보가 끝나면 확보 번호·만료 시각을, 실패하면 이유와 충돌한 좌석 번호를 전달함
public record SeatHoldResult(
        Long holdId, LocalDateTime expiresAt, SeatHoldErrorCode errorCode, List<Long> conflictSeatIds
) {
    // 응답에 담은 좌석 목록을 복사함
    public SeatHoldResult {
        conflictSeatIds = List.copyOf(conflictSeatIds);
    }

    // 성공 시 서버가 저장한 확보 번호와 만료 시각을 반환함
    public static SeatHoldResult held(long holdId, LocalDateTime expiresAt) {
        return new SeatHoldResult(holdId, expiresAt, null, List.of());
    }

    // 좌석 충돌 이외의 실패 이유를 반환함
    public static SeatHoldResult failure(SeatHoldErrorCode errorCode) {
        return new SeatHoldResult(null, null, errorCode, List.of());
    }

    // 전체 요청을 실패 처리하고 점유 중인 좌석 번호를 반환함
    public static SeatHoldResult conflict(List<Long> seatIds) {
        return new SeatHoldResult(null, null, SeatHoldErrorCode.SEAT_CONFLICT, seatIds);
    }

    // 실패 이유가 없으면 확보에 성공했음을 나타냄
    public boolean success() {
        return errorCode == null;
    }
}
