package cinema.dto.admin;

import java.util.List;

// 영화별 예매 통계와 같은 시점의 전체 합계를 제공함
public record BookingStatsResult(String errorCode, List<MovieRow> movies) {
    // 누적 관객과 확정 인원은 명 단위로, 확정 예매와 취소는 건 단위로 전달함
    public record Counts(long audience, long activeBookings, long activePeople, long cancellations) {}

    // 제목이 같은 영화도 영화 번호로 구분함
    public record MovieRow(long movieId, String title, Counts counts) {}

    // 집계 순서를 유지하고 조회 실패 시 영화별 수치가 섞이지 않도록 확인함
    public BookingStatsResult {
        movies = List.copyOf(movies);
        boolean invalidFailure = errorCode != null && (errorCode.isBlank() || !movies.isEmpty());
        if (invalidFailure) {
            throw new IllegalArgumentException("통계 목록과 오류 코드가 일치하지 않습니다.");
        }
    }

    // 등록된 영화가 없어도 정상 조회로 처리함
    public boolean success() {
        return errorCode == null;
    }

    // 집계에 실패하면 빈 목록과 오류 코드를 반환함
    public static BookingStatsResult failure(String code) {
        boolean missingError = code == null || code.isBlank();
        if (missingError) {
            throw new IllegalArgumentException("통계 조회 실패에는 오류 코드가 필요합니다.");
        }
        return new BookingStatsResult(code, List.of());
    }

    // 별도 서버 요청 없이 영화별 표의 값을 더해 전체 합계를 계산함
    public Counts total() {
        long audience = 0;
        long activeBookings = 0;
        long activePeople = 0;
        long cancellations = 0;
        for (MovieRow movie : movies) {
            Counts counts = movie.counts();
            audience += counts.audience();
            activeBookings += counts.activeBookings();
            activePeople += counts.activePeople();
            cancellations += counts.cancellations();
        }
        return new Counts(audience, activeBookings, activePeople, cancellations);
    }
}
