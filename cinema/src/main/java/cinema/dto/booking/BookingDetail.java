package cinema.dto.booking;

import java.time.LocalDateTime;
import java.util.List;

// 확정된 예매의 관람 정보와 예매 당시 금액을 완료·내역 화면에 전달함
public record BookingDetail(
        BookingSummary summary, String rating, int runtimeMinutes, PaymentMethod paymentMethod, PriceQuote priceQuote
) {
    // 예매번호, 회차, 관람 인원과 좌석, 예매 상태를 전달함
    public record BookingSummary(
            String bookingNumber,
            long showtimeId,
            String movieTitle,
            String auditoriumName,
            LocalDateTime startsAt,
            AudienceCounts audience,
            List<BookedSeat> seats,
            LocalDateTime bookedAt,
            BookingStatus status
    ) {
        // 예매 당시 좌석 목록이 변경되지 않도록 복사함
        public BookingSummary {
            seats = List.copyOf(seats);
        }
    }

    // 좌석 번호와 예매 당시 표시된 좌석명을 전달함
    public record BookedSeat(long seatId, String seatName) {}

    // 저장된 예매가 유효한지 또는 취소됐는지 나타냄
    public enum BookingStatus {
        ACTIVE,    // 결제가 승인되어 예매가 확정된 상태를 나타냄
        CANCELLED  // 확정된 예매를 취소한 상태를 나타냄
    }
}
