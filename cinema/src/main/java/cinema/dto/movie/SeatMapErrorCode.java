package cinema.dto.movie;

// 회차의 좌석 배치를 불러오지 못한 이유를 나타냄
public enum SeatMapErrorCode {
    INVALID_INPUT,      // 회차 번호가 0 이하인 요청을 받았음을 나타냄
    SHOWTIME_NOT_FOUND, // 요청한 회차를 찾지 못했음을 나타냄
    SHOWTIME_CLOSED,    // 상영이 이미 시작되어 좌석 선택이 마감됐음을 나타냄
    SERVER_ERROR,       // DB 조회가 실패했거나 응답 형식이 잘못됐음을 나타냄
    NETWORK_ERROR,      // 서버에 연결하지 못했거나 응답 도중 연결이 끊겼음을 나타냄
    REQUEST_TIMEOUT    // 소켓 연결 또는 응답 대기 시간이 초과됐음을 나타냄
}
