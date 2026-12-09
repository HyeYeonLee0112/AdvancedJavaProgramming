package cinema.client.transport;

import cinema.dto.booking.QuoteRequest;
import cinema.dto.booking.QuoteResult;

// 예매 화면이 서버에 금액을 요청할 때 사용할 메서드를 선언함
public interface BookingClient {
    // 선택한 회차와 인원으로 계산한 예매 예정 금액을 조회함
    QuoteResult getQuote(QuoteRequest request);
}
