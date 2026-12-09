package cinema.protocol;

import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.PriceQuote;
import cinema.dto.booking.QuoteRequest;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

// 요금 조회 요청과 금액 응답을 같은 순서로 쓰고 읽게 함
public final class BookingProtocol {
    public static final String GET_QUOTE = "GET_QUOTE";

    private BookingProtocol() {}

    // 회차 번호와 네 가지 유형의 인원을 차례대로 씀
    public static void writeQuoteRequest(DataOutputStream output, QuoteRequest request) throws IOException {
        AudienceCounts audience = request.audience();
        output.writeLong(request.showtimeId());
        output.writeInt(audience.general());
        output.writeInt(audience.youth());
        output.writeInt(audience.senior());
        output.writeInt(audience.preferential());
    }

    // 회차 번호와 인원을 전송 순서대로 읽음
    public static QuoteRequest readQuoteRequest(DataInputStream input) throws IOException {
        long showtimeId = input.readLong();
        int general = input.readInt();
        int youth = input.readInt();
        int senior = input.readInt();
        int preferential = input.readInt();
        return new QuoteRequest(showtimeId, new AudienceCounts(general, youth, senior, preferential));
    }

    // 화면에 표시할 금액과 할인율을 전송함
    public static void writePriceQuote(DataOutputStream output, PriceQuote quote) throws IOException {
        output.writeInt(quote.unitPrice());
        output.writeInt(quote.baseAmount());
        output.writeInt(quote.discountAmount());
        output.writeInt(quote.totalAmount());
        output.writeInt(quote.discountRate());
    }

    // 금액과 할인율을 전송 순서대로 복원함
    public static PriceQuote readPriceQuote(DataInputStream input) throws IOException {
        int unitPrice = input.readInt();
        int baseAmount = input.readInt();
        int discountAmount = input.readInt();
        int totalAmount = input.readInt();
        int discountRate = input.readInt();
        return new PriceQuote(unitPrice, baseAmount, discountAmount, totalAmount, discountRate);
    }
}
