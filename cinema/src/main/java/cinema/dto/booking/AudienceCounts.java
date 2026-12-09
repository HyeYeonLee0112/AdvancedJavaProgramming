package cinema.dto.booking;

// 관람 유형별 인원을 전달하고 합계가 1~6명인지 확인함
public record AudienceCounts(int general, int youth, int senior, int preferential) {
    // 입력이 매우 큰 경우에도 합계가 int 범위를 넘어서 잘못 계산되지 않도록 함
    public long total() {
        return (long) general + youth + senior + preferential;
    }

    // 유형별 인원이 0 이상이고 전체 인원이 1~6명인지 확인함
    public boolean isValid() {
        boolean hasNegativeCount = general < 0 || youth < 0 || senior < 0 || preferential < 0;
        long count = total();
        boolean isTotalInRange = count >= 1 && count <= 6;
        return !hasNegativeCount && isTotalInRange;
    }
}
