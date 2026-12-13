package cinema.dto.admin;

import java.util.List;

// 관리자 시간표 조회와 편성 변경 결과로 회차 목록, 저장한 번호 또는 거절 사유를 전달함
public record ScreeningResult(
        AdminErrorCode errorCode, long screeningId, List<Hall> halls, List<ScreeningCard> cards
) {
    // 편성된 회차가 없는 관도 선택할 수 있도록 회차와 별도로 상영관 정보를 전달함
    public record Hall(long id, String name) {}

    // 서버와 클라이언트 양쪽에서 결과를 만든 뒤 원본 목록이 바뀌어도 응답 내용을 유지함
    public ScreeningResult {
        halls = List.copyOf(halls);
        cards = List.copyOf(cards);
    }

    // 회차가 없는 날도 오류 코드가 없으면 조회 성공으로 판단함
    public boolean success() {
        return errorCode == null;
    }

    // 전체 상영관과 선택한 날짜의 회차를 함께 반환함
    public static ScreeningResult listed(List<Hall> halls, List<ScreeningCard> cards) {
        return new ScreeningResult(null, 0, halls, cards);
    }

    // 추가·변경 시 현재 회차 번호를, 삭제 시 편성에서 제외한 번호를 반환함
    public static ScreeningResult saved(long id) {
        boolean missingId = id <= 0;
        if (missingId) {
            throw new IllegalArgumentException("저장한 회차 번호는 양수여야 합니다.");
        }
        return new ScreeningResult(null, id, List.of(), List.of());
    }

    // 편성 시간 충돌 이외의 거절 사유를 반환함
    public static ScreeningResult failure(AdminErrorCode error) {
        boolean missingError = error == null;
        if (missingError) {
            throw new IllegalArgumentException("실패 응답에는 오류 코드가 필요합니다.");
        }
        return new ScreeningResult(error, 0, List.of(), List.of());
    }

    // 겹친 영화와 상영관, 시간 범위를 확인할 수 있도록 충돌한 회차만 반환함
    public static ScreeningResult conflict(List<ScreeningCard> cards) {
        return new ScreeningResult(AdminErrorCode.TIME_CONFLICT, 0, List.of(), cards);
    }
}
