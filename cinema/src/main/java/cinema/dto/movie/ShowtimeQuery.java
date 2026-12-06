package cinema.dto.movie;

import java.time.LocalDate;

// 관람일에 시작하는 회차의 조회 조건을 화면에서 서버로 전달함
// movieId는 movies.id이며 null이면 모든 상영작의 회차를 조회함
public record ShowtimeQuery(Long movieId, LocalDate date, TimeBand timeBand) {
    // 영화 번호와 조회 날짜가 유효하며 MVP 1의 전체 시간대 요청인지 확인함
    public boolean isValid() {
        boolean isMovieIdValid = movieId == null || movieId > 0;

        // 조회에 사용하는 관람일 0시와 다음 날 0시가 모두 MySQL DATETIME 범위에 있어야 함
        boolean isDateValid = date != null
                && date.getYear() >= 1000
                && date.isBefore(LocalDate.of(9999, 12, 31));

        return isMovieIdValid && isDateValid && timeBand == TimeBand.ALL;
    }
}
