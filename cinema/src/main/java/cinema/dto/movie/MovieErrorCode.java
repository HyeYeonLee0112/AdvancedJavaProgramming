package cinema.dto.movie;

// 영화 목록과 상세를 불러오지 못한 이유를 공통 이름으로 정함.
public enum MovieErrorCode {
    INVALID_INPUT,   // 영화 번호가 0 이하인 상세 조회를 요청함.
    MOVIE_NOT_FOUND, // 요청한 번호에 해당하는 상영작을 찾지 못함.
    SERVER_ERROR,    // DB 조회에 실패했거나 서버 응답의 형식이 잘못됨.
    NETWORK_ERROR,   // 서버에 연결할 수 없거나 응답을 받다가 연결이 끊김.
    REQUEST_TIMEOUT  // 서버에 연결하거나 응답을 기다리는 제한 시간을 넘김.
}