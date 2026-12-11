package cinema.client.transport;

import cinema.dto.booking.BookingAttemptResult;
import cinema.dto.booking.BookingDetailResult;
import cinema.dto.booking.BookingErrorCode;
import cinema.dto.booking.CancelBookingResult;
import cinema.dto.booking.CreateBookingRequest;
import cinema.dto.booking.CreateBookingResult;
import cinema.dto.booking.MyBookingsResult;
import cinema.dto.booking.PriceQuote;
import cinema.dto.booking.QuoteErrorCode;
import cinema.dto.booking.QuoteRequest;
import cinema.dto.booking.QuoteResult;
import cinema.dto.booking.ReleaseSeatHoldRequest;
import cinema.dto.booking.SeatHoldErrorCode;
import cinema.dto.booking.SeatHoldRequest;
import cinema.dto.booking.SeatHoldResult;
import cinema.protocol.BookingProtocol;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.time.format.DateTimeParseException;
import java.util.Optional;

// 예매 관련 요청을 소켓 서버에 보내고 화면에서 사용할 결과와 통신 오류를 반환함
public final class SocketBookingClient implements BookingClient {
    private static final InetSocketAddress SERVER_ADDRESS = new InetSocketAddress("127.0.0.1", 5100);
    private static final int CONNECT_TIMEOUT_MILLIS = 2_000;
    private static final int READ_TIMEOUT_MILLIS = 5_000;
    private static final int MAX_BOOKING_NUMBER_LENGTH = 40;

    // S05와 동일한 서버에 접속하고 요금 응답 또는 오류 코드를 읽음
    @Override
    public QuoteResult getQuote(QuoteRequest request) {
        boolean invalidRequest = request == null || !request.isValid();
        if (invalidRequest) {
            return QuoteResult.failure(QuoteErrorCode.INVALID_INPUT);
        }

        try (Socket socket = new Socket()) {
            DataOutputStream output = startRequest(socket, BookingProtocol.GET_QUOTE);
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

    // 기존 좌석 확보 명령을 호출하고 확보 번호·만료 시각 또는 오류를 읽음
    @Override
    public SeatHoldResult holdSeats(SeatHoldRequest request) {
        boolean invalidRequest = request == null || !request.isValid();
        if (invalidRequest) {
            return SeatHoldResult.failure(SeatHoldErrorCode.INVALID_INPUT);
        }
        try (Socket socket = new Socket()) {
            DataOutputStream output = startRequest(socket, BookingProtocol.HOLD_SEATS);
            BookingProtocol.writeSeatHoldRequest(output, request);
            output.flush();

            DataInputStream input = new DataInputStream(socket.getInputStream());
            return BookingProtocol.readSeatHoldResult(input);
        } catch (SocketTimeoutException timeout) {
            return SeatHoldResult.failure(SeatHoldErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return SeatHoldResult.failure(SeatHoldErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException | DateTimeParseException error) {
            return SeatHoldResult.failure(SeatHoldErrorCode.SERVER_ERROR);
        }
    }

    // 현재 회원의 좌석 임시 확보를 해제하고 실패 이유가 있는 경우에만 반환함
    @Override
    public Optional<BookingErrorCode> releaseSeatHold(ReleaseSeatHoldRequest request) {
        boolean invalidRequest = request == null || request.holdId() <= 0;
        if (invalidRequest) {
            return Optional.of(BookingErrorCode.INVALID_INPUT);
        }
        try (Socket socket = new Socket()) {
            DataOutputStream output = startRequest(socket, BookingProtocol.RELEASE_SEAT_HOLD);
            BookingProtocol.writeReleaseSeatHoldRequest(output, request);
            output.flush();

            DataInputStream input = new DataInputStream(socket.getInputStream());
            return BookingProtocol.readReleaseSeatHoldResult(input);
        } catch (SocketTimeoutException timeout) {
            return Optional.of(BookingErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return Optional.of(BookingErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException error) {
            return Optional.of(BookingErrorCode.SERVER_ERROR);
        }
    }

    // 예매 확정을 한 번 요청하고 시간 초과나 연결 종료 시 화면이 결과를 확인할 수 있게 함
    @Override
    public CreateBookingResult createBooking(CreateBookingRequest request) {
        boolean invalidRequest = request == null || !request.isValid() || request.requestId() == null;
        if (invalidRequest) {
            return CreateBookingResult.failure(BookingErrorCode.INVALID_INPUT);
        }
        try (Socket socket = new Socket()) {
            DataOutputStream output = startRequest(socket, BookingProtocol.CREATE_BOOKING);
            BookingProtocol.writeCreateBookingRequest(output, request);
            output.flush();

            DataInputStream input = new DataInputStream(socket.getInputStream());
            return BookingProtocol.readCreateBookingResult(input);
        } catch (SocketTimeoutException timeout) {
            return CreateBookingResult.failure(BookingErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return CreateBookingResult.failure(BookingErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException | DateTimeParseException error) {
            return CreateBookingResult.failure(BookingErrorCode.SERVER_ERROR);
        }
    }

    // 처음 보낸 요청 번호로 결과를 조회하고 저장 결과 미확인과 통신 실패를 구분함
    @Override
    public BookingAttemptResult findBookingAttempt(String sessionToken, String requestId) {
        boolean invalidRequest = requestId == null || requestId.isBlank();
        if (invalidRequest) {
            return BookingAttemptResult.failure(BookingErrorCode.INVALID_INPUT);
        }
        try (Socket socket = new Socket()) {
            DataOutputStream output = startRequest(socket, BookingProtocol.FIND_BOOKING_ATTEMPT);
            BookingProtocol.writeBookingAttemptRequest(output, sessionToken, requestId);
            output.flush();

            DataInputStream input = new DataInputStream(socket.getInputStream());
            return BookingProtocol.readBookingAttemptResult(input);
        } catch (SocketTimeoutException timeout) {
            return BookingAttemptResult.failure(BookingErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return BookingAttemptResult.failure(BookingErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException | DateTimeParseException error) {
            return BookingAttemptResult.failure(BookingErrorCode.SERVER_ERROR);
        }
    }

    // 로그인 세션으로 본인 예매 내역을 요청하고 목록 또는 오류를 읽음
    @Override
    public MyBookingsResult listMyBookings(String sessionToken) {
        try (Socket socket = new Socket()) {
            DataOutputStream output = startRequest(socket, BookingProtocol.LIST_MY_BOOKINGS);
            BookingProtocol.writeMyBookingsRequest(output, sessionToken);
            output.flush();

            DataInputStream input = new DataInputStream(socket.getInputStream());
            return BookingProtocol.readMyBookingsResult(input);
        } catch (SocketTimeoutException timeout) {
            return MyBookingsResult.failure(BookingErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return MyBookingsResult.failure(BookingErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException | DateTimeParseException error) {
            return MyBookingsResult.failure(BookingErrorCode.SERVER_ERROR);
        }
    }

    // 예매번호로 본인 예매 상세를 요청하고 상세 또는 오류를 읽음
    @Override
    public BookingDetailResult getMyBooking(String sessionToken, String bookingNumber) {
        boolean invalidBookingNumber = isInvalidBookingNumber(bookingNumber);
        if (invalidBookingNumber) {
            return BookingDetailResult.failure(BookingErrorCode.INVALID_INPUT);
        }

        try (Socket socket = new Socket()) {
            DataOutputStream output = startRequest(socket, BookingProtocol.GET_MY_BOOKING);
            BookingProtocol.writeBookingNumberRequest(output, sessionToken, bookingNumber);
            output.flush();

            DataInputStream input = new DataInputStream(socket.getInputStream());
            return BookingProtocol.readMyBookingResult(input);
        } catch (SocketTimeoutException timeout) {
            return BookingDetailResult.failure(BookingErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return BookingDetailResult.failure(BookingErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException | DateTimeParseException error) {
            return BookingDetailResult.failure(BookingErrorCode.SERVER_ERROR);
        }
    }

    // 본인 예매의 전체 취소를 요청하고 취소된 상세 또는 오류를 읽음
    @Override
    public CancelBookingResult cancelBooking(String sessionToken, String bookingNumber) {
        boolean invalidBookingNumber = isInvalidBookingNumber(bookingNumber);
        if (invalidBookingNumber) {
            return CancelBookingResult.failure(BookingErrorCode.INVALID_INPUT);
        }

        try (Socket socket = new Socket()) {
            DataOutputStream output = startRequest(socket, BookingProtocol.CANCEL_BOOKING);
            BookingProtocol.writeBookingNumberRequest(output, sessionToken, bookingNumber);
            output.flush();

            DataInputStream input = new DataInputStream(socket.getInputStream());
            return BookingProtocol.readCancelBookingResult(input);
        } catch (SocketTimeoutException timeout) {
            return CancelBookingResult.failure(BookingErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return CancelBookingResult.failure(BookingErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException | DateTimeParseException error) {
            return CancelBookingResult.failure(BookingErrorCode.SERVER_ERROR);
        }
    }

    // 상세 조회와 취소에 필요한 예매번호가 비어 있거나 저장 길이를 넘는지 확인함
    private static boolean isInvalidBookingNumber(String bookingNumber) {
        return bookingNumber == null || bookingNumber.isBlank() || bookingNumber.length() > MAX_BOOKING_NUMBER_LENGTH;
    }

    // 기존 연결·응답 대기 제한을 적용하고 요청의 첫 값으로 명령 이름을 씀
    private static DataOutputStream startRequest(Socket socket, String command) throws IOException {
        socket.connect(SERVER_ADDRESS, CONNECT_TIMEOUT_MILLIS);
        socket.setSoTimeout(READ_TIMEOUT_MILLIS);
        DataOutputStream output = new DataOutputStream(socket.getOutputStream());
        output.writeUTF(command);
        return output;
    }
}
