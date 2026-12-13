package cinema.dto.admin;

import java.util.List;

// 영화별 예매 통계와 같은 시점의 전체 합계를 제공함
public record BookingStatsResult(String errorCode, List<MovieRow> movies) {
    // 좌석만 임시로 확보한 상태는 네 가지 통계에서 모두 제외함
    public record Counts(
            long audience,       // 상영 기간에 시작해 상영을 마친 회차의 확정 인원만 누적 관객으로 집계함
            long activeBookings, // 상영 예정과 상영 중인 회차도 포함해 취소되지 않은 예매 건수를 집계함
            long activePeople,   // 확정 예매의 일반·청소년·경로·우대 인원을 모두 더해 명 단위로 집계함
            long cancellations   // 여러 좌석을 함께 예매해도 그 예매를 취소하면 1건으로 집계함
    ) {}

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

    // 조회 사이에 발생한 취소로 영화별 표와 전체 합계가 달라지지 않도록 같은 목록을 합산함
    // 실패 응답도 목록이 비어 있으므로 화면에서는 success()를 먼저 확인한 뒤 합계를 표시함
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
