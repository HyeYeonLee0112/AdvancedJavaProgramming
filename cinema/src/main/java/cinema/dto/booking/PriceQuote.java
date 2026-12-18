package cinema.dto.booking;

import java.time.LocalDateTime;
import java.time.LocalTime;

// 인당 요금과 기본 합계·할인액·최종 금액을 원 단위로 전달함
public record PriceQuote(
        int unitPrice, int baseAmount, int discountAmount, int totalAmount, int discountRate
) {
    private static final int UNIT_PRICE = 12_000;
    private static final LocalTime LATE_NIGHT_START = LocalTime.of(22, 0);
    private static final LocalTime LATE_NIGHT_END = LocalTime.of(6, 0);
    private static final int LATE_NIGHT_DISCOUNT_RATE = 10;

    // 22시부터 다음 날 6시 전까지 시작하는 회차에 10% 할인을 적용함
    public static PriceQuote calculate(AudienceCounts audience, LocalDateTime startsAt) {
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
