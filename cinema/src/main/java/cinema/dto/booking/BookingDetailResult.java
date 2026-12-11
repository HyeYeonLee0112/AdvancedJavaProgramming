package cinema.dto.booking;

// 선택한 본인 예매의 상세 정보 또는 조회 오류를 전달함
public record BookingDetailResult(boolean success, BookingDetail booking, BookingErrorCode errorCode) {
    // 조회 결과에 상세 정보와 오류가 동시에 들어가지 않도록 확인함
    public BookingDetailResult {
        boolean invalidResult = success ? booking == null || errorCode != null
                : booking != null || errorCode == null;
        if (invalidResult) {
            throw new IllegalArgumentException("예매 상세 조회 결과와 오류 코드가 일치하지 않습니다.");
        }
    }

    // 상태와 결제·관람 정보가 담긴 예매 상세를 반환함
    public static BookingDetailResult success(BookingDetail booking) {
        return new BookingDetailResult(true, booking, null);
    }

    // 예매 상세를 조회하지 못한 이유를 반환함
    public static BookingDetailResult failure(BookingErrorCode errorCode) {
        return new BookingDetailResult(false, null, errorCode);
    }
}
