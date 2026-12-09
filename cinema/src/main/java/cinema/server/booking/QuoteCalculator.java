package cinema.server.booking;

import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.PriceQuote;
import java.time.LocalDateTime;
import java.time.LocalTime;

// 검증이 끝난 인원과 회차 시작 시각으로 기본요금과 심야 할인을 계산함
final class QuoteCalculator {
    private static final int UNIT_PRICE = 12_000;
    private static final LocalTime LATE_NIGHT_START = LocalTime.of(22, 0);
    private static final LocalTime LATE_NIGHT_END = LocalTime.of(6, 0);
    private static final int LATE_NIGHT_DISCOUNT_RATE = 10;

    // 22시부터 다음 날 6시 전까지 시작하는 회차에 10% 할인을 적용함
    PriceQuote calculate(AudienceCounts audience, LocalDateTime startsAt) {
        int count = Math.toIntExact(audience.total());
        int baseAmount = UNIT_PRICE * count;
        LocalTime startTime = startsAt.toLocalTime();
        boolean isLateNight = !startTime.isBefore(LATE_NIGHT_START) || startTime.isBefore(LATE_NIGHT_END);
        int discountRate = isLateNight ? LATE_NIGHT_DISCOUNT_RATE : 0;
        int discountAmount = baseAmount * discountRate / 100;
        int totalAmount = baseAmount - discountAmount;
        return new PriceQuote(UNIT_PRICE, baseAmount, discountAmount, totalAmount, discountRate);
    }
}
