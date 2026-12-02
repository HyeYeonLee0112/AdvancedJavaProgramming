package cinema.dto.movie;

import java.time.LocalDate;

// 대표 영화 소개와 영화 정보 창에 보여 줄 상세 정보를 담음.
public record MovieDetail(
        MovieSummary summary, String synopsis, LocalDate releaseDate, boolean rerelease,
        String officialUrl, String backdropRef
) {
}