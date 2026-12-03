package cinema.dto.movie;

import java.time.LocalDate;

// 대표 영화 소개와 영화 정보 창에 보여 줄 상세 정보를 담음.
public record MovieDetail(
        MovieSummary summary, String synopsis, String officialUrl, String backdropRef
) {
    // 홈 예제가 사용하던 개봉일을 요약에서 반환함.
    public LocalDate releaseDate() {
        return summary.releaseDate();
    }

    // 재개봉 여부를 요약에서 반환함.
    public boolean rerelease() {
        return summary.rerelease();
    }
}