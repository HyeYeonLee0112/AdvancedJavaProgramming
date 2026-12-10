package cinema.dto.booking;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;

// 로그인 세션과 확보한 좌석, 사용자가 확인한 금액을 예매 확정에 전달함
public record CreateBookingRequest(
        String sessionToken,
        long holdId,
        long showtimeId,
        AudienceCounts audience,
        List<Long> seatIds,
        PaymentMethod paymentMethod,
        int expectedTotalAmount,
        UUID requestId
) {
    // 요청을 만든 뒤 좌석 목록이 바뀌지 않도록 복사함
    public CreateBookingRequest {
        seatIds = List.copyOf(seatIds);
    }

    // 공통 입력을 검증하며 세션과 MVP 2의 요청 번호는 서버가 별도로 확인함
    public boolean isValid() {
        boolean hasValidIds = holdId > 0 && showtimeId > 0;
        boolean hasValidAudience = audience != null && audience.isValid();
        boolean hasMatchingSeatCount = hasValidAudience && seatIds.size() == audience.total();
        boolean hasUniqueSeats = new HashSet<>(seatIds).size() == seatIds.size();
        boolean hasPositiveSeats = seatIds.stream().allMatch(seatId -> seatId > 0);
        boolean hasValidPayment = paymentMethod != null && expectedTotalAmount >= 0;
        return hasValidIds && hasMatchingSeatCount && hasUniqueSeats && hasPositiveSeats && hasValidPayment;
    }

    // 요청을 로그에 출력할 때 세션 토큰을 숨김
    @Override
    public String toString() {
        return "CreateBookingRequest[holdId=" + holdId + ", showtimeId=" + showtimeId
                + ", requestId=" + requestId + "]";
    }
}
