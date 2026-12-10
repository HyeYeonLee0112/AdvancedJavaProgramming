package cinema.dto.booking;

// 로그인 세션과 해제할 좌석 확보 번호를 서버에 전달함
public record ReleaseSeatHoldRequest(String sessionToken, long holdId) {
    // 요청을 로그에 출력할 때 세션 토큰을 숨김
    @Override
    public String toString() {
        return "ReleaseSeatHoldRequest[holdId=" + holdId + "]";
    }
}
