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
import java.sql.SQLException;
import java.util.OptionalLong;

// 로그인한 회원의 예매 확정·조회·취소를 처리하고 소켓으로 응답함
public final class BookingRequestHandler {
    private final AuthService authService;
    private final BookingDao bookings = new BookingDao();

    // 로그인과 좌석 확보에서 쓰는 인증 서비스를 공유함
    public BookingRequestHandler(AuthService authService) {
        this.authService = authService;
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
        CreateBookingResult result = createBooking(request);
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
        BookingAttemptResult result = findBookingAttempt(request);
        BookingProtocol.writeBookingAttemptResult(output, result);
    }

    // 로그인한 회원의 예매 목록을 조회하고 빈 내역도 성공으로 응답함
    public void listMyBookings(DataInputStream input, DataOutputStream output) throws IOException {
        String sessionToken = BookingProtocol.readMyBookingsRequest(input);
        OptionalLong member = authService.findSessionMember(sessionToken);
        boolean sessionMissing = member.isEmpty();
        if (sessionMissing) {
            BookingProtocol.writeMyBookingsResult(output, MyBookingsResult.failure(BookingErrorCode.SESSION_EXPIRED));
            return;
        }

        MyBookingsResult result;
        try {
            result = bookings.listMyBookings(member.orElseThrow());
        } catch (SQLException | IllegalStateException error) {
            System.err.println("예매 목록을 조회하지 못했습니다.");
            result = MyBookingsResult.failure(BookingErrorCode.SERVER_ERROR);
        }
        BookingProtocol.writeMyBookingsResult(output, result);
    }

    // 세션에 해당하는 회원의 예매번호만 상세 조회함
    public void getMyBooking(DataInputStream input, DataOutputStream output) throws IOException {
        BookingNumberQuery request = BookingProtocol.readBookingNumberRequest(input);
        OptionalLong member = authService.findSessionMember(request.sessionToken());
        boolean sessionMissing = member.isEmpty();
        if (sessionMissing) {
            BookingProtocol.writeMyBookingResult(output, BookingDetailResult.failure(BookingErrorCode.SESSION_EXPIRED));
            return;
        }

        BookingDetailResult result;
        try {
            result = bookings.getMyBooking(member.orElseThrow(), request.bookingNumber());
        } catch (SQLException | IllegalStateException error) {
            System.err.println("예매 상세를 조회하지 못했습니다.");
            result = BookingDetailResult.failure(BookingErrorCode.SERVER_ERROR);
        }
        BookingProtocol.writeMyBookingResult(output, result);
    }

    // 세션으로 본인 예매를 전체 취소하고 트랜잭션이 끝난 뒤 결과를 응답함
    public void cancelBooking(DataInputStream input, DataOutputStream output) throws IOException {
        BookingNumberQuery request = BookingProtocol.readBookingNumberRequest(input);
        OptionalLong member = authService.findSessionMember(request.sessionToken());
        boolean sessionMissing = member.isEmpty();
        if (sessionMissing) {
            BookingProtocol.writeCancelBookingResult(output, CancelBookingResult.failure(BookingErrorCode.SESSION_EXPIRED));
            return;
        }

        CancelBookingResult result;
        try {
            result = bookings.cancelBooking(member.orElseThrow(), request.bookingNumber());
        } catch (SQLException | IllegalStateException error) {
            System.err.println("예매를 취소하지 못했습니다.");
            result = CancelBookingResult.failure(BookingErrorCode.SERVER_ERROR);
        }
        BookingProtocol.writeCancelBookingResult(output, result);
    }

    // 세션에서 구한 회원 번호로 확정을 요청해 클라이언트가 회원을 지정하지 못하게 함
    private CreateBookingResult createBooking(CreateBookingRequest request) {
        OptionalLong member = authService.findSessionMember(request.sessionToken());
        boolean sessionMissing = member.isEmpty();
        if (sessionMissing) {
            return CreateBookingResult.failure(BookingErrorCode.SESSION_EXPIRED);
        }
        try {
            return bookings.createBooking(member.orElseThrow(), request);
        } catch (SQLException | IllegalStateException error) {
            System.err.println("예매를 확정하지 못했습니다.");
            return CreateBookingResult.failure(BookingErrorCode.SERVER_ERROR);
        }
    }

    // 회원 번호와 요청 번호를 함께 전달해 다른 회원의 예매가 조회되지 않게 함
    private BookingAttemptResult findBookingAttempt(BookingAttemptQuery request) {
        OptionalLong member = authService.findSessionMember(request.sessionToken());
        boolean sessionMissing = member.isEmpty();
        if (sessionMissing) {
            return BookingAttemptResult.failure(BookingErrorCode.SESSION_EXPIRED);
        }
        try {
            return bookings.findBookingAttempt(member.orElseThrow(), request.requestId());
        } catch (SQLException | IllegalStateException error) {
            System.err.println("결제 요청 결과를 조회하지 못했습니다.");
            return BookingAttemptResult.failure(BookingErrorCode.SERVER_ERROR);
        }
    }
}
