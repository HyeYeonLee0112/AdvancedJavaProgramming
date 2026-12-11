package cinema.client.transport;

import cinema.dto.booking.BookingAttemptResult;
import cinema.dto.booking.BookingDetailResult;
import cinema.dto.booking.BookingErrorCode;
import cinema.dto.booking.CancelBookingResult;
import cinema.dto.booking.CreateBookingRequest;
import cinema.dto.booking.CreateBookingResult;
import cinema.dto.booking.MyBookingsResult;
import cinema.dto.booking.QuoteRequest;
import cinema.dto.booking.QuoteResult;
import cinema.dto.booking.ReleaseSeatHoldRequest;
import cinema.dto.booking.SeatHoldRequest;
import cinema.dto.booking.SeatHoldResult;
import java.util.Optional;

// 예매 화면이 견적·좌석 확보·예매 확정·내역 조회·전체 취소를 호출할 규격을 선언함
public interface BookingClient {
    // 선택한 회차와 인원으로 계산한 예매 예정 금액을 조회함
    QuoteResult getQuote(QuoteRequest request);

    // 로그인한 회원이 선택한 좌석을 결제 전에 임시 확보함
    SeatHoldResult holdSeats(SeatHoldRequest request);

    // 임시 확보를 해제하고 실패한 경우에만 오류를 반환함
    Optional<BookingErrorCode> releaseSeatHold(ReleaseSeatHoldRequest request);

    // 마지막으로 확인한 금액으로 모의 결제와 예매 확정을 요청함
    CreateBookingResult createBooking(CreateBookingRequest request);

    // 로그인한 회원이 같은 요청 번호로 저장된 확정 결과를 조회함
    BookingAttemptResult findBookingAttempt(String sessionToken, String requestId);

    // 로그인한 회원의 예매 내역을 최신순으로 조회함
    MyBookingsResult listMyBookings(String sessionToken);

    // 예매번호에 해당하는 본인 예매의 상세를 조회함
    BookingDetailResult getMyBooking(String sessionToken, String bookingNumber);

    // 본인 예매를 전체 취소하고 취소된 상세를 반환함
    CancelBookingResult cancelBooking(String sessionToken, String bookingNumber);
}
