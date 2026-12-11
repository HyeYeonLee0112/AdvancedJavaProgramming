package cinema.server.booking;

import cinema.dto.booking.PriceQuote;
import cinema.dto.booking.QuoteErrorCode;
import cinema.dto.booking.QuoteRequest;
import cinema.protocol.BookingProtocol;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.sql.SQLException;
import java.util.Optional;

// 회차와 인원을 확인하고 서버에서 계산한 예매 예정 금액을 응답함
public final class QuoteRequestHandler {
    private final QuoteShowtimeDao showtimes = new QuoteShowtimeDao();
    private final QuoteCalculator calculator = new QuoteCalculator();

    // 회차가 열려 있는지 확인한 뒤에만 예매 예정 금액을 보냄
    public void getQuote(DataInputStream input, DataOutputStream output) throws IOException {
        QuoteRequest request = BookingProtocol.readQuoteRequest(input);
        boolean invalidRequest = !request.isValid();
        if (invalidRequest) {
            writeFailure(output, QuoteErrorCode.INVALID_INPUT);
            return;
        }

        Optional<QuoteShowtimeDao.ShowtimeForQuote> result;
        try {
            result = showtimes.findForQuote(request.showtimeId());
        } catch (SQLException | IllegalStateException error) {
            System.err.println("금액 계산에 필요한 회차를 조회하지 못했습니다.");
            writeFailure(output, QuoteErrorCode.SERVER_ERROR);
            return;
        }

        boolean showtimeMissing = result.isEmpty();
        if (showtimeMissing) {
            writeFailure(output, QuoteErrorCode.SHOWTIME_NOT_FOUND);
            return;
        }
        QuoteShowtimeDao.ShowtimeForQuote showtime = result.orElseThrow();
        boolean showtimeClosed = showtime.closed();
        if (showtimeClosed) {
            writeFailure(output, QuoteErrorCode.SHOWTIME_CLOSED);
            return;
        }

        PriceQuote quote = calculator.calculate(request.audience(), showtime.startsAt());
        output.writeBoolean(true);
        BookingProtocol.writePriceQuote(output, quote);
    }

    // 실패 여부와 오류 코드를 소켓에 씀
    private static void writeFailure(DataOutputStream output, QuoteErrorCode errorCode) throws IOException {
        output.writeBoolean(false);
        output.writeUTF(errorCode.name());
    }
}
