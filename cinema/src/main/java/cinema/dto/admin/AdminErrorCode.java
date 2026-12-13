package cinema.dto.admin;

// 영화 관리·상영 편성·예매 현황·통계의 실패 사유를 통일하고 상수 이름을 그대로 소켓으로 전송함
public enum AdminErrorCode {
    INVALID_INPUT,       // 요청에 필요한 번호, 날짜 또는 입력값이 잘못된 경우에 사용함
    SESSION_EXPIRED,     // 로그인 세션이 없거나 만료된 경우에 사용함
    ACCESS_DENIED,       // 일반 로그인 세션이거나 현재 관리자 권한이 없는 경우에 사용함
    MOVIE_NOT_FOUND,     // 요청한 영화가 없는 경우에 사용함
    ACTIVE_BOOKINGS,     // 확정 예매 때문에 종영 또는 회차 변경·삭제가 불가능한 경우에 사용함
    SCREENING_NOT_FOUND, // 회차가 없거나 편성에서 제외된 경우에 사용함
    HALL_NOT_FOUND,      // 요청한 상영관이 없는 경우에 사용함
    ALREADY_STARTED,     // 이미 시작한 회차를 편성하거나 변경하려는 경우에 사용함
    INVALID_MOVE,        // 시간표에서 허용되지 않는 방식으로 회차를 옮긴 경우에 사용함
    OUT_OF_PERIOD,       // 회차 시작일이 영화의 판매 가능 기간을 벗어난 경우에 사용함
    TIME_CONFLICT,       // 같은 상영관의 다른 회차와 시간이 겹친 경우에 사용함
    SERVER_ERROR,        // 서버 처리에 실패했거나 응답 형식이 잘못된 경우에 사용함
    NETWORK_ERROR,       // 서버에 연결할 수 없거나 통신이 끊긴 경우에 사용함
    REQUEST_TIMEOUT      // 연결 또는 응답 대기 시간을 초과한 경우에 사용함
}
