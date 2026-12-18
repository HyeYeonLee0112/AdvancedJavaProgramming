package cinema.server.booking;

import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.PriceQuote;
import java.time.LocalDateTime;

// 검증이 끝난 인원과 회차 시작 시각으로 기본요금과 심야 할인을 계산함
final class QuoteCalculator {
    // 화면에서 보낸 금액을 신뢰하지 않고 서버가 조회한 회차 시각으로 다시 계산함
    PriceQuote calculate(AudienceCounts audience, LocalDateTime startsAt) {
        return PriceQuote.calculate(audience, startsAt);
    }
}
