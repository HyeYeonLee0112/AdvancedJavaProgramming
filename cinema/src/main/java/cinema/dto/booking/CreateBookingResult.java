package cinema.dto.booking;

import java.util.List;

// 성공 시 확정된 예매를 전달하고 실패 시 오류와 다음 행동에 필요한 정보를 전달함
public record CreateBookingResult(
        boolean success,
        BookingDetail booking,
        BookingErrorCode errorCode,
        PriceQuote updatedQuote,
        List<Long> conflictSeatIds
) {
    // 금액 변경에는 새 견적을, 좌석 충돌에는 충돌 좌석 번호만 담도록 확인함
    public CreateBookingResult {
        conflictSeatIds = List.copyOf(conflictSeatIds);
        boolean invalidBooking = success ? booking == null || errorCode != null
                : booking != null || errorCode == null;
        boolean needsUpdatedQuote = errorCode == BookingErrorCode.PRICE_CHANGED;
        boolean needsConflictSeats = errorCode == BookingErrorCode.SEAT_CONFLICT;
        boolean hasUpdatedQuote = updatedQuote != null;
        boolean hasConflictSeats = !conflictSeatIds.isEmpty();
        boolean invalidResult = invalidBooking || needsUpdatedQuote != hasUpdatedQuote || needsConflictSeats != hasConflictSeats;
        if (invalidResult) {
            throw new IllegalArgumentException("예매 확정 결과와 오류 정보가 일치하지 않습니다.");
        }
    }

    // 저장이 끝난 예매의 상세 정보를 반환함
    public static CreateBookingResult success(BookingDetail booking) {
        return new CreateBookingResult(true, booking, null, null, List.of());
    }

    // 별도 데이터가 필요 없는 실패 이유를 반환함
    public static CreateBookingResult failure(BookingErrorCode errorCode) {
        return new CreateBookingResult(false, null, errorCode, null, List.of());
    }

    // 사용자가 새 금액을 확인할 수 있도록 갱신된 견적을 반환함
    public static CreateBookingResult priceChanged(PriceQuote updatedQuote) {
        return new CreateBookingResult(false, null, BookingErrorCode.PRICE_CHANGED, updatedQuote, List.of());
    }

    // 다시 선택해야 할 좌석의 번호를 반환함
    public static CreateBookingResult seatConflict(List<Long> conflictSeatIds) {
        return new CreateBookingResult(false, null, BookingErrorCode.SEAT_CONFLICT, null, conflictSeatIds);
    }
}
