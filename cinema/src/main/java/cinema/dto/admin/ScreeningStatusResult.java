package cinema.dto.admin;

import cinema.dto.booking.AudienceCounts;
import cinema.dto.movie.SeatInfo;
import java.time.LocalDateTime;
import java.util.List;

// 관리자에게 선택한 회차의 인원과 좌석도 또는 조회 실패 이유를 전달함
public record ScreeningStatusResult(String errorCode, Status status) {
    // 같은 영화가 여러 관에서 동시에 시작할 수 있어 회차와 관 번호를 함께 전달함
    public record Status(
            long screeningId, long movieId, String title, long hallId, String hall,
            LocalDateTime start, LocalDateTime end, AudienceCounts confirmed, List<SeatInfo> seats
    ) {
        // 조회 이후 원본 목록이 변경돼도 응답의 좌석 수와 상태를 유지함
        public Status {
            seats = List.copyOf(seats);
        }

        // 선택한 상영관의 실제 좌석 수를 반환함
        public int totalSeats() {
            return seats.size();
        }

        // 확정 인원에 포함되지 않는 임시 확보 좌석도 잔여석에서 제외함
        public int remaining() {
            int count = 0;
            for (SeatInfo seat : seats) {
                boolean free = seat.available();
                if (free) {
                    count++;
                }
            }
            return count;
        }
    }

    // 성공하면 현황만, 실패하면 오류 코드만 담도록 확인함
    public ScreeningStatusResult {
        boolean missingStatus = status == null;
        boolean hasError = errorCode != null && !errorCode.isBlank();
        boolean invalid = missingStatus ? !hasError : errorCode != null;
        if (invalid) {
            throw new IllegalArgumentException("회차 현황과 오류 코드가 일치하지 않습니다.");
        }
    }

    // 확정 예매가 없는 회차도 조회에 성공할 수 있음을 구분함
    public boolean success() {
        return errorCode == null;
    }

    // 조회가 실패하면 이전 회차의 정보를 섞지 않고 거절 사유만 반환함
    public static ScreeningStatusResult failure(String code) {
        return new ScreeningStatusResult(code, null);
    }
}
