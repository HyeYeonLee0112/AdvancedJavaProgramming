package cinema.dto.booking;

// 예매 확정·조회·취소에 실패한 이유를 구분함
public enum BookingErrorCode {
    INVALID_INPUT,      // 회차·인원·좌석 또는 결제 입력이 올바르지 않음을 나타냄
    SESSION_EXPIRED,    // 유효한 로그인 세션을 찾을 수 없음을 나타냄
    BOOKING_NOT_FOUND,  // 본인 명의로 조회하거나 취소할 예매가 없음을 나타냄
    SHOWTIME_NOT_FOUND, // 요청한 회차를 찾을 수 없거나 영화가 종영했음을 나타냄
    SHOWTIME_CLOSED,    // 해당 회차가 이미 시작했음을 나타냄
    HOLD_NOT_FOUND,     // 사용할 수 있는 본인의 좌석 확보를 찾을 수 없음을 나타냄
    HOLD_EXPIRED,       // 좌석 확보의 최초 만료 시각이 지났음을 나타냄
    SEAT_CONFLICT,      // 요청 좌석 중 확정할 수 없는 좌석이 있음을 나타냄
    PRICE_CHANGED,      // 최종 결제 금액을 다시 확인해야 함을 나타냄
    PAYMENT_DECLINED,   // 모의 결제 승인이 거절됐음을 나타냄
    SERVER_ERROR,       // 서버가 예매를 처리하는 중 오류가 발생했음을 나타냄
    NETWORK_ERROR,      // 서버에 연결할 수 없거나 연결이 끊겼음을 나타냄
    REQUEST_TIMEOUT    // 연결 또는 응답 대기 시간이 초과됐음을 나타냄
}
