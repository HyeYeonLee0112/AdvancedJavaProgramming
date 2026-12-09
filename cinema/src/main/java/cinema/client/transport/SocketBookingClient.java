package cinema.client.transport;

import cinema.dto.booking.PriceQuote;
import cinema.dto.booking.QuoteErrorCode;
import cinema.dto.booking.QuoteRequest;
import cinema.dto.booking.QuoteResult;
import cinema.protocol.BookingProtocol;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;

// 금액 조회를 소켓 서버에 보내고 화면에서 읽을 결과로 복원함
public final class SocketBookingClient implements BookingClient {
    private static final InetSocketAddress SERVER_ADDRESS = new InetSocketAddress("127.0.0.1", 5100);
    private static final int CONNECT_TIMEOUT_MILLIS = 2_000;
    private static final int READ_TIMEOUT_MILLIS = 5_000;

    // S05와 동일한 서버에 접속하고 요금 응답 또는 오류 코드를 읽음
    @Override
    public QuoteResult getQuote(QuoteRequest request) {
        boolean invalidRequest = request == null || !request.isValid();
        if (invalidRequest) {
            return QuoteResult.failure(QuoteErrorCode.INVALID_INPUT);
        }

        try (Socket socket = new Socket()) {
            socket.connect(SERVER_ADDRESS, CONNECT_TIMEOUT_MILLIS);
            socket.setSoTimeout(READ_TIMEOUT_MILLIS);

            DataOutputStream output = new DataOutputStream(socket.getOutputStream());
            output.writeUTF(BookingProtocol.GET_QUOTE);
            BookingProtocol.writeQuoteRequest(output, request);
            output.flush();

            DataInputStream input = new DataInputStream(socket.getInputStream());
            boolean success = input.readBoolean();
            if (!success) {
                return QuoteResult.failure(QuoteErrorCode.valueOf(input.readUTF()));
            }

            PriceQuote quote = BookingProtocol.readPriceQuote(input);
            return new QuoteResult(true, quote, null);
        } catch (SocketTimeoutException timeout) {
            return QuoteResult.failure(QuoteErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return QuoteResult.failure(QuoteErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException error) {
            return QuoteResult.failure(QuoteErrorCode.SERVER_ERROR);
        }
    }
}
