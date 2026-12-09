package cinema.protocol;

import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.PriceQuote;
import cinema.dto.booking.QuoteRequest;
import cinema.dto.booking.SeatHoldRequest;
import cinema.dto.booking.SeatHoldResult;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// 요금 조회와 좌석 임시 확보의 소켓 요청·응답 순서를 정함
public final class BookingProtocol {
    public static final String GET_QUOTE = "GET_QUOTE";
    public static final String HOLD_SEATS = "HOLD_SEATS";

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

    // 로그인 토큰과 결제 시도 번호, 회차·인원·좌석을 읽음
    public static SeatHoldRequest readSeatHoldRequest(DataInputStream input) throws IOException {
        String sessionToken = input.readUTF();
        UUID attemptId = UUID.fromString(input.readUTF());
        QuoteRequest selection = readQuoteRequest(input);
        int count = input.readInt();
        boolean invalidCount = count < 1 || count > SeatHoldRequest.MAX_SEATS;
        if (invalidCount) {
            throw new IllegalArgumentException("좌석은 한 번에 1~6개까지 요청할 수 있습니다.");
        }
        List<Long> seatIds = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            seatIds.add(input.readLong());
        }
        return new SeatHoldRequest(sessionToken, attemptId, selection.showtimeId(), selection.audience(), seatIds);
    }

    // 성공이면 확보 번호·만료 시각, 실패이면 오류와 충돌 좌석 번호를 씀
    public static void writeSeatHoldResult(DataOutputStream output, SeatHoldResult result) throws IOException {
        boolean success = result.success();
        output.writeBoolean(success);
        if (success) {
            output.writeLong(result.holdId());
            output.writeUTF(result.expiresAt().toString());
        } else {
            output.writeUTF(result.errorCode().name());
            output.writeInt(result.conflictSeatIds().size());
            for (long seatId : result.conflictSeatIds()) {
                output.writeLong(seatId);
            }
        }
    }
}
