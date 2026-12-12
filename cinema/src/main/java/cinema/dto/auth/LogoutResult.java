package cinema.dto.auth;

// 서버에서 로그아웃 요청을 처리한 결과와 실패 이유를 전달함.
public record LogoutResult(boolean success, AuthErrorCode errorCode) {

    // 성공과 실패에 맞게 오류 코드가 들어 있는지 확인함.
    public LogoutResult {
        boolean hasErrorCode = errorCode != null;
        if (success == hasErrorCode) {
            throw new IllegalArgumentException("로그아웃 실패 응답에만 오류 코드가 필요합니다.");
        }
    }
}
