package cinema.dto.booking;

// 선택한 회차와 관람 유형별 인원을 요금 계산에 전달함
public record QuoteRequest(long showtimeId, AudienceCounts audience) {
    // 회차 번호와 관람 인원 입력을 확인함
    public boolean isValid() {
        boolean hasShowtimeId = showtimeId > 0;
        boolean hasValidAudience = audience != null && audience.isValid();
        return hasShowtimeId && hasValidAudience;
    }
}
