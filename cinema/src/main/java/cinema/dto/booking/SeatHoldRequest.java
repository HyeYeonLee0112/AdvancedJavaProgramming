package cinema.dto.booking;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;

// 로그인 세션과 결제 시도 번호로 확보할 회차·인원·좌석을 전달함
public record SeatHoldRequest(
        String sessionToken, UUID attemptId, long showtimeId, AudienceCounts audience, List<Long> seatIds
) {
    public static final int MAX_SEATS = 6;

    // 요청 이후 좌석 목록이 바뀌지 않도록 복사함
    public SeatHoldRequest {
        seatIds = List.copyOf(seatIds);
    }

    // 회차와 인원, 요청 좌석의 개수·중복·번호를 검사함
    public boolean isValid() {
        boolean hasShowtime = showtimeId > 0;
        boolean hasValidAudience = audience != null && audience.isValid();
        boolean hasValidSeatCount = hasValidAudience && seatIds.size() == audience.total();
        boolean hasUniqueSeats = new HashSet<>(seatIds).size() == seatIds.size();
        boolean hasPositiveIds = seatIds.stream().allMatch(id -> id > 0);
        return attemptId != null && hasShowtime && hasValidSeatCount && hasUniqueSeats && hasPositiveIds;
    }
}
