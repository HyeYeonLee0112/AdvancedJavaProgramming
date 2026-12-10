package cinema.dto.booking;

// 결제 요청 번호로 찾은 예매 또는 아직 확인되지 않은 상태를 전달함
public record BookingAttemptResult(Status status, BookingDetail booking, BookingErrorCode errorCode) {
    // 조회의 성공 여부와 저장된 예매가 확인됐는지를 구분함
    public enum Status {
        CONFIRMED,     // 요청 번호로 저장된 예매를 찾았음을 나타냄
        NOT_CONFIRMED, // 아직 저장된 결과가 보이지 않아 처리 결과를 판단할 수 없음을 나타냄
        FAILED         // 조회 입력이나 서버 처리에 오류가 있었음을 나타냄
    }

    // 상태에 해당하는 예매 또는 오류만 담도록 확인함
    public BookingAttemptResult {
        boolean statusMissing = status == null;
        boolean detailMismatch = (status == Status.CONFIRMED) != (booking != null);
        boolean errorMismatch = (status == Status.FAILED) != (errorCode != null);
        boolean invalidResult = statusMissing || detailMismatch || errorMismatch;
        if (invalidResult) {
            throw new IllegalArgumentException("결제 요청 조회 상태와 결과가 일치하지 않습니다.");
        }
    }

    // 서버에서 확정한 예매 상세를 반환함
    public static BookingAttemptResult confirmed(BookingDetail booking) {
        return new BookingAttemptResult(Status.CONFIRMED, booking, null);
    }

    // 아직 확인 가능한 저장 결과가 없음을 반환함
    public static BookingAttemptResult notConfirmed() {
        return new BookingAttemptResult(Status.NOT_CONFIRMED, null, null);
    }

    // 조회할 수 없었던 이유를 반환함
    public static BookingAttemptResult failure(BookingErrorCode errorCode) {
        return new BookingAttemptResult(Status.FAILED, null, errorCode);
    }
}
