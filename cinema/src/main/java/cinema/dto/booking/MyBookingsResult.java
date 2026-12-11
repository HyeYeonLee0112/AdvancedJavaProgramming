package cinema.dto.booking;

import cinema.dto.booking.BookingDetail.BookingSummary;
import java.util.List;

// 본인 예매 목록이나 조회 오류를 전달하며 빈 내역도 성공으로 표현함
public record MyBookingsResult(boolean success, List<BookingSummary> bookings, BookingErrorCode errorCode) {
    // 목록을 복사하고 조회 실패 응답에 예매가 섞이지 않도록 확인함
    public MyBookingsResult {
        bookings = List.copyOf(bookings);
        boolean invalidResult = success ? errorCode != null : errorCode == null || !bookings.isEmpty();
        if (invalidResult) {
            throw new IllegalArgumentException("예매 목록 조회 결과와 오류 코드가 일치하지 않습니다.");
        }
    }

    // 내역이 없으면 빈 목록을 담아 조회 성공을 반환함
    public static MyBookingsResult success(List<BookingSummary> bookings) {
        return new MyBookingsResult(true, bookings, null);
    }

    // 내역을 조회하지 못한 이유를 반환함
    public static MyBookingsResult failure(BookingErrorCode errorCode) {
        return new MyBookingsResult(false, List.of(), errorCode);
    }
}
