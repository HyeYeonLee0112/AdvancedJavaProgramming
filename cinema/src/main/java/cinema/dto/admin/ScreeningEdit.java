package cinema.dto.admin;

import java.time.LocalDateTime;

// 편성 추가·수정에 필요한 관과 시작 일시, 편집 방식을 전달하며 종료 일시는 서버에서 계산함
public record ScreeningEdit(long hallId, LocalDateTime start, Mode mode) {
    // 편집 방식에 따라 서버에서 확인할 이동 범위를 구분함
    public enum Mode {
        FORM,       // 추가 또는 편집 양식에서 관과 시작 일시를 지정함
        MOVIE_DRAG, // 영화별 시간표에서 같은 날 같은 관의 시작 시각만 변경함
        HALL_DRAG   // 상영관별 시간표에서 같은 날의 관과 시작 시각을 변경함
    }

    // 상영관 번호와 편집 방식이 있고 시작 일시가 분 단위인지 확인함
    public boolean valid() {
        boolean validHallId = hallId > 0;
        if (!validHallId) {
            return false;
        }
        boolean hasRequiredValues = start != null && mode != null;
        return hasRequiredValues && start.getSecond() == 0 && start.getNano() == 0;
    }
}
