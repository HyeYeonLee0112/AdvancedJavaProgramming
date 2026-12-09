package cinema.dto.booking;

// 인당 요금과 기본 합계·할인액·최종 금액을 원 단위로 전달함
public record PriceQuote(
        int unitPrice, int baseAmount, int discountAmount, int totalAmount, int discountRate
) {}
