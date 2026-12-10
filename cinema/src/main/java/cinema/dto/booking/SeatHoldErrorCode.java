package cinema.dto.booking;

// 결제 진입 전 좌석을 확보할 수 없었던 이유를 구분함
public enum SeatHoldErrorCode {
    INVALID_INPUT,      // 회차·인원·좌석 또는 재시도 조건이 잘못됐음을 나타냄
    SESSION_EXPIRED,    // 유효한 로그인 세션을 찾지 못했음을 나타냄
    SHOWTIME_NOT_FOUND, // 상영 중인 영화의 회차를 찾지 못했음을 나타냄
    SHOWTIME_CLOSED,    // 해당 회차가 이미 시작했음을 나타냄
    SEAT_CONFLICT,      // 요청한 좌석 중 일부가 이미 확정됐거나 확보 중임을 나타냄
    HOLD_EXPIRED,       // 같은 결제 시도의 최초 확보가 이미 만료됐음을 나타냄
    SERVER_ERROR,       // 좌석 확보를 DB에 기록하거나 확인하지 못했음을 나타냄
    NETWORK_ERROR,      // 연결할 수 없거나 연결이 끊겨 확보 결과를 받지 못했음을 나타냄
    REQUEST_TIMEOUT     // 연결이나 응답 대기 시간이 초과됐음을 나타냄
}
