package cinema.dto.admin;

// 관리자 영화 조회와 저장에 실패한 이유를 서버와 클라이언트가 같은 이름으로 구분함
public enum AdminMovieErrorCode {
    INVALID_INPUT,   // 영화 번호, 등록값 또는 상영 기간이 잘못된 경우에 사용함
    SESSION_EXPIRED, // 로그인 세션이 없거나 만료된 경우에 사용함
    ACCESS_DENIED,   // 현재 회원에게 관리자 권한이 없는 경우에 사용함
    MOVIE_NOT_FOUND, // 변경할 영화 번호가 DB에 없는 경우에 사용함
    ACTIVE_BOOKINGS, // 미종료 회차의 확정 예매 때문에 종영할 수 없는 경우에 사용함
    SERVER_ERROR,    // 서버 처리에 실패했거나 응답 형식이 잘못된 경우에 사용함
    NETWORK_ERROR,   // 서버에 연결할 수 없거나 통신이 끊긴 경우에 사용함
    REQUEST_TIMEOUT  // 연결 또는 응답 대기 시간을 초과한 경우에 사용함
}
