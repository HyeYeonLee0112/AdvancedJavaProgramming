package cinema.server.booking;

import cinema.dto.booking.PriceQuote;
import cinema.dto.booking.QuoteErrorCode;
import cinema.dto.booking.QuoteRequest;
import cinema.dto.booking.QuoteResult;
import java.sql.SQLException;
import java.util.Optional;

// 관람 인원과 회차 상태를 확인하고 예매 가능한 회차의 예상 금액을 계산함
public final class QuoteService {
    private final QuoteShowtimeDao showtimes = new QuoteShowtimeDao();
    private final QuoteCalculator calculator = new QuoteCalculator();

    // 로그인 없이 견적을 조회하며 예매 확정과 같은 요금 계산 규칙을 사용함
    QuoteResult getQuote(QuoteRequest request) {
        boolean invalidRequest = request == null || !request.isValid();
        if (invalidRequest) {
            return QuoteResult.failure(QuoteErrorCode.INVALID_INPUT);
        }

        Optional<QuoteShowtimeDao.ShowtimeForQuote> result;
        try {
            result = showtimes.findForQuote(request.showtimeId());
        } catch (SQLException | IllegalStateException error) {
            System.err.println("금액 계산에 필요한 회차를 조회하지 못했습니다.");
            return QuoteResult.failure(QuoteErrorCode.SERVER_ERROR);
        }

        // 조회 대상에서 제외된 회차와 이미 시작한 회차를 구분함
        boolean showtimeMissing = result.isEmpty();
        if (showtimeMissing) {
            return QuoteResult.failure(QuoteErrorCode.SHOWTIME_NOT_FOUND);
        }
        QuoteShowtimeDao.ShowtimeForQuote showtime = result.orElseThrow();
        boolean showtimeClosed = showtime.closed();
        if (showtimeClosed) {
            return QuoteResult.failure(QuoteErrorCode.SHOWTIME_CLOSED);
        }

        PriceQuote quote = calculator.calculate(request.audience(), showtime.startsAt());
        return new QuoteResult(true, quote, null);
    }
}
