package cinema.server.booking;

// 카드 모의 승인 여부를 외부 결제사에 연결하지 않고 반환함
final class MockPaymentService {
    private final boolean approvalEnabled;

    // 서버 기본 동작은 카드 모의 승인으로 설정함
    MockPaymentService() {
        this(true);
    }

    // 검증에서 승인과 거절을 고정해 각각 재현할 수 있게 함
    MockPaymentService(boolean approvalEnabled) {
        this.approvalEnabled = approvalEnabled;
    }

    // 저장 전에 모의 카드 승인 결과를 반환함
    boolean approveCard() {
        return approvalEnabled;
    }
}
