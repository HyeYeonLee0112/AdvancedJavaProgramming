package cinema.dto.booking;

import cinema.dto.booking.BookingDetail.BookingStatus;

// 전체 취소된 예매의 상세 정보 또는 취소 오류를 전달함
public record CancelBookingResult(boolean success, BookingDetail booking, BookingErrorCode errorCode) {
    // 취소 성공에는 취소 상태의 예매 상세만 담도록 확인함
    public CancelBookingResult {
        boolean hasSummary = booking != null && booking.summary() != null;
        boolean cancelled = hasSummary && booking.summary().status() == BookingStatus.CANCELLED;
        boolean invalidResult = success ? !cancelled || errorCode != null
                : booking != null || errorCode == null;
        if (invalidResult) {
            throw new IllegalArgumentException("예매 취소 결과와 오류 코드가 일치하지 않습니다.");
        }
    }

    // 취소가 반영된 예매 상세를 반환함
    public static CancelBookingResult success(BookingDetail booking) {
        return new CancelBookingResult(true, booking, null);
    }

    // 예매를 취소하지 못한 이유를 반환함
    public static CancelBookingResult failure(BookingErrorCode errorCode) {
        return new CancelBookingResult(false, null, errorCode);
    }
}
