package cinema.dto.booking;

// 모의 결제에서 선택하고 예매에 저장할 수단을 구분함
public enum PaymentMethod {
    CARD,          // 카드 승인 흐름을 시연함
    BANK_TRANSFER, // 무통장입금 수단 선택을 시연함
    SAMSUNG_PAY,   // 삼성페이 수단 선택을 시연함
    KAKAO_PAY      // 카카오페이 수단 선택을 시연함
}
