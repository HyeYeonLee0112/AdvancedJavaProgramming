package cinema.dto.booking;

// 예매 금액을 계산할 수 없었던 이유를 구분함
public enum QuoteErrorCode {
    INVALID_INPUT,      // 회차 번호나 인원이 입력 조건에 맞지 않음을 나타냄
    SHOWTIME_NOT_FOUND, // 상영 중인 영화의 회차를 찾을 수 없음을 나타냄
    SHOWTIME_CLOSED,    // 회차가 이미 시작했음을 나타냄
    SERVER_ERROR,       // DB 조회가 실패했거나 응답 형식이 잘못됐음을 나타냄
    NETWORK_ERROR,      // 서버에 연결하지 못했거나 연결이 끊겼음을 나타냄
    REQUEST_TIMEOUT     // 소켓 연결 시간 또는 응답 대기 시간을 넘겼음을 나타냄
}
