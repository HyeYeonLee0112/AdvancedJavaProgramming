package cinema.server.booking;

import cinema.dto.booking.QuoteRequest;
import cinema.dto.booking.QuoteResult;
import cinema.protocol.BookingProtocol;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

// 소켓에서 예매 금액 조회 요청을 읽고 서비스의 처리 결과를 전송함
public final class QuoteRequestHandler {
    private final QuoteService service;

    // 서버에서 생성한 예매 금액 조회 서비스를 전달받음
    public QuoteRequestHandler(QuoteService service) {
        this.service = service;
    }

    // 성공 여부를 먼저 기록한 뒤 계산된 금액 또는 오류 코드를 전송함
    public void getQuote(DataInputStream input, DataOutputStream output) throws IOException {
        QuoteRequest request = BookingProtocol.readQuoteRequest(input);
        QuoteResult result = service.getQuote(request);

        boolean success = result.success();
        output.writeBoolean(success);
        if (success) {
            BookingProtocol.writePriceQuote(output, result.quote());
        } else {
            output.writeUTF(result.errorCode().name());
        }
    }
}
