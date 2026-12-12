package cinema.dto.admin;

import java.time.LocalDate;

// 관리자 영화 카드에 제목과 장르·관람등급·상영시간, 판매 기간과 현재 상태를 전달함
public record AdminMovieSummary(
        long movieId, String title, String genre, String rating, int runtimeMinutes,
        LocalDate releaseDate, LocalDate endDate, MovieStatus status
) {
    // 서버가 개봉일과 종영일, 판매 중지 여부를 확인해 정한 상태를 구분함
    public enum MovieStatus {
        UPCOMING, // 개봉일 전이라 개봉 예정으로 표시함
        SHOWING,  // 판매 기간 안에 있어 상영 중으로 표시함
        ENDED,    // 종영일이 지나 자동으로 판매가 끝난 상태를 표시함
        SUSPENDED // 관리자가 즉시 종영해 날짜 변경만으로 판매가 재개되지 않는 상태를 표시함
    }
}
