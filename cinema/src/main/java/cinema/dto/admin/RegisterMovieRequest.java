package cinema.dto.admin;

import java.time.LocalDate;

// 새 영화의 등록값을 정리하고 DB 조회 없이 확인할 수 있는 입력 조건을 검사함
public record RegisterMovieRequest(
        String title, String genre, String rating, int runtimeMinutes,
        LocalDate releaseDate, LocalDate endDate, String synopsis
) {
    // 필수 입력의 공백을 제거하고 생략한 줄거리는 DB에 저장할 빈 문자열로 통일함
    public RegisterMovieRequest {
        title = normalize(title);
        genre = normalize(genre);
        rating = normalize(rating);
        synopsis = normalize(synopsis);
    }

    // 빈 입력을 같은 방식으로 검사할 수 있게 정리함
    private static String normalize(String value) {
        return value == null ? "" : value.strip();
    }

    // 상영시간은 분 단위이며 종영일 미정과 개봉 당일 종영을 허용함
    public boolean isValid() {
        boolean validTitle = !title.isEmpty() && title.length() <= 160;
        boolean validGenre = !genre.isEmpty() && genre.length() <= 40;
        boolean validRating = !rating.isEmpty() && rating.length() <= 30;
        boolean validRuntime = runtimeMinutes > 0 && runtimeMinutes <= 65535;
        boolean validPeriod = releaseDate != null && (endDate == null || !endDate.isBefore(releaseDate));
        return validTitle && validGenre && validRating && validRuntime && validPeriod && synopsis.length() <= 1500;
    }
}
