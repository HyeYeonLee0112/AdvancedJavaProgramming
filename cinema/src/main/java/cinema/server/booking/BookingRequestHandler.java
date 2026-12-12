package cinema.server.booking;

import cinema.dto.booking.BookingAttemptResult;
import cinema.dto.booking.BookingDetailResult;
import cinema.dto.booking.BookingErrorCode;
import cinema.dto.booking.CancelBookingResult;
import cinema.dto.booking.CreateBookingRequest;
import cinema.dto.booking.CreateBookingResult;
import cinema.dto.booking.MyBookingsResult;
import cinema.protocol.BookingProtocol;
import cinema.protocol.BookingProtocol.BookingAttemptQuery;
import cinema.protocol.BookingProtocol.BookingNumberQuery;
import cinema.server.auth.AuthService;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

// 예매 확정·조회·취소 요청을 소켓에서 읽고 서비스가 반환한 결과를 전송함
public final class BookingRequestHandler {
    private final BookingService service;

    // 로그인 때 발급한 세션을 확인하도록 같은 인증 서비스를 전달함
    public BookingRequestHandler(AuthService authService) {
        this.service = new BookingService(authService);
    }

    // 예매 확정 요청을 읽고 성공과 실패에 맞는 응답을 전송함
    public void createBooking(DataInputStream input, DataOutputStream output) throws IOException {
        CreateBookingRequest request;
        try {
            request = BookingProtocol.readCreateBookingRequest(input);
        } catch (IllegalArgumentException error) {
            BookingProtocol.writeCreateBookingResult(output, CreateBookingResult.failure(BookingErrorCode.INVALID_INPUT));
            return;
        }
        CreateBookingResult result = service.createBooking(request);
        BookingProtocol.writeCreateBookingResult(output, result);
    }

    // 결과 조회 요청을 읽고 로그인한 회원의 응답만 전송함
    public void findBookingAttempt(DataInputStream input, DataOutputStream output) throws IOException {
        BookingAttemptQuery request;
        try {
            request = BookingProtocol.readBookingAttemptRequest(input);
        } catch (IllegalArgumentException error) {
            BookingProtocol.writeBookingAttemptResult(output, BookingAttemptResult.failure(BookingErrorCode.INVALID_INPUT));
            return;
        }
        BookingAttemptResult result = service.findBookingAttempt(request.sessionToken(), request.requestId());
        BookingProtocol.writeBookingAttemptResult(output, result);
    }

    // 예매 목록 요청에서 세션 토큰을 읽고 결과를 전송함
    public void listMyBookings(DataInputStream input, DataOutputStream output) throws IOException {
        String token = BookingProtocol.readMyBookingsRequest(input);
        MyBookingsResult result = service.listMyBookings(token);
        BookingProtocol.writeMyBookingsResult(output, result);
    }

    // 세션 토큰과 예매번호를 전달하고 예매 상세를 응답함
    public void getMyBooking(DataInputStream input, DataOutputStream output) throws IOException {
        BookingNumberQuery request = BookingProtocol.readBookingNumberRequest(input);
        BookingDetailResult result = service.getMyBooking(request.sessionToken(), request.bookingNumber());
        BookingProtocol.writeMyBookingResult(output, result);
    }

    // 세션 토큰과 예매번호를 전달하고 전체 취소 결과를 응답함
    public void cancelBooking(DataInputStream input, DataOutputStream output) throws IOException {
        BookingNumberQuery request = BookingProtocol.readBookingNumberRequest(input);
        CancelBookingResult result = service.cancelBooking(request.sessionToken(), request.bookingNumber());
        BookingProtocol.writeCancelBookingResult(output, result);
    }
}
