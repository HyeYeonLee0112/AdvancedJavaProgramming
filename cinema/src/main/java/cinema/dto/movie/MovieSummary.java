package cinema.dto.movie;

// 영화 카드와 영화 선택 목록에 필요한 기본 정보를 영화 한 편씩 담음.
public record MovieSummary(
        long movieId, String title, String englishTitle, String searchAlias,
        String genre, String rating, int runtimeMinutes, String posterRef
) {
    // 영화 선택 목록에서 사용할 제목을 반환함.
    @Override
    public String toString() {
        return title;
    }
}