package cinema.server.booking;

import cinema.dto.booking.PaymentMethod;

// 선택된 결제수단에 대해 외부 결제사에 연결하지 않고 모의 승인 여부를 반환함
public final class MockPaymentService {
    private final boolean approvalEnabled;

    // 서버 기본 동작은 네 결제수단을 모두 모의 승인하도록 설정함
    public MockPaymentService() {
        this(true);
    }

    // 검증에서 승인과 거절을 고정해 각각 재현할 수 있게 함
    MockPaymentService(boolean approvalEnabled) {
        this.approvalEnabled = approvalEnabled;
    }

    // 결제수단을 선택한 요청에 설정된 모의 승인 결과를 반환함
    boolean approve(PaymentMethod paymentMethod) {
        return paymentMethod != null && approvalEnabled;
    }
}
