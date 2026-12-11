package cinema.protocol;

import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.BookingAttemptResult;
import cinema.dto.booking.BookingDetail;
import cinema.dto.booking.BookingDetail.BookedSeat;
import cinema.dto.booking.BookingDetail.BookingStatus;
import cinema.dto.booking.BookingDetail.BookingSummary;
import cinema.dto.booking.BookingDetailResult;
import cinema.dto.booking.BookingErrorCode;
import cinema.dto.booking.CancelBookingResult;
import cinema.dto.booking.CreateBookingRequest;
import cinema.dto.booking.CreateBookingResult;
import cinema.dto.booking.MyBookingsResult;
import cinema.dto.booking.PaymentMethod;
import cinema.dto.booking.PriceQuote;
import cinema.dto.booking.QuoteRequest;
import cinema.dto.booking.ReleaseSeatHoldRequest;
import cinema.dto.booking.SeatHoldErrorCode;
import cinema.dto.booking.SeatHoldRequest;
import cinema.dto.booking.SeatHoldResult;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

// 견적, 좌석 확보·해제, 예매 확정·결과 조회의 소켓 전송 순서를 정함
public final class BookingProtocol {
    public static final String GET_QUOTE = "GET_QUOTE";
    public static final String HOLD_SEATS = "HOLD_SEATS";
    public static final String RELEASE_SEAT_HOLD = "RELEASE_SEAT_HOLD";
    public static final String CREATE_BOOKING = "CREATE_BOOKING";
    public static final String FIND_BOOKING_ATTEMPT = "FIND_BOOKING_ATTEMPT";
    public static final String LIST_MY_BOOKINGS = "LIST_MY_BOOKINGS";
    public static final String GET_MY_BOOKING = "GET_MY_BOOKING";
    public static final String CANCEL_BOOKING = "CANCEL_BOOKING";

    private BookingProtocol() {}

    // 로그인 세션과 조회할 결제 요청 번호를 결과 조회 처리기에 전달함
    public record BookingAttemptQuery(String sessionToken, UUID requestId) {
        // 조회 요청을 로그에 출력할 때 세션 토큰을 숨김
        @Override
        public String toString() {
            return "BookingAttemptQuery[requestId=" + requestId + "]";
        }
    }

    // 상세 조회와 전체 취소에 필요한 세션과 예매번호를 보관함
    public record BookingNumberQuery(String sessionToken, String bookingNumber) {
        // 요청을 로그에 출력할 때 세션 토큰을 숨김
        @Override
        public String toString() {
            return "BookingNumberQuery[bookingNumber=" + bookingNumber + "]";
        }
    }

    // 회차 번호와 네 가지 유형의 인원을 차례대로 씀
    public static void writeQuoteRequest(DataOutputStream output, QuoteRequest request) throws IOException {
        output.writeLong(request.showtimeId());
        writeAudience(output, request.audience());
    }

    // 회차 번호와 인원을 전송 순서대로 읽음
    public static QuoteRequest readQuoteRequest(DataInputStream input) throws IOException {
        long showtimeId = input.readLong();
        return new QuoteRequest(showtimeId, readAudience(input));
    }

    // 좌석 확보 요청을 기존 서버가 읽는 순서대로 씀
    public static void writeSeatHoldRequest(DataOutputStream output, SeatHoldRequest request) throws IOException {
        writeSessionToken(output, request.sessionToken());
        output.writeUTF(request.attemptId().toString());
        output.writeLong(request.showtimeId());
        writeAudience(output, request.audience());
        writeSeatIds(output, request.seatIds());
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
        List<Long> seatIds = readSeatIds(input, 1);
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
            writeSeatIds(output, result.conflictSeatIds());
        }
    }

    // 기존 확보 응답을 유지해 오류인 경우에도 충돌 좌석 수와 목록을 읽음
    public static SeatHoldResult readSeatHoldResult(DataInputStream input) throws IOException {
        boolean success = input.readBoolean();
        if (success) {
            long holdId = input.readLong();
            LocalDateTime expiresAt = LocalDateTime.parse(input.readUTF());
            return SeatHoldResult.held(holdId, expiresAt);
        }
        SeatHoldErrorCode error = SeatHoldErrorCode.valueOf(input.readUTF());
        List<Long> conflictSeatIds = readSeatIds(input, 0);
        return new SeatHoldResult(null, null, error, conflictSeatIds);
    }

    // 해제 요청의 세션과 확보 번호를 전송함
    public static void writeReleaseSeatHoldRequest(DataOutputStream output, ReleaseSeatHoldRequest request)
            throws IOException {
        writeSessionToken(output, request.sessionToken());
        output.writeLong(request.holdId());
    }

    // 해제할 확보를 로그인한 회원과 대조할 수 있도록 두 값을 읽음
    public static ReleaseSeatHoldRequest readReleaseSeatHoldRequest(DataInputStream input) throws IOException {
        return new ReleaseSeatHoldRequest(input.readUTF(), input.readLong());
    }

    // 해제 성공 여부를 쓰고 실패한 경우에만 오류 코드를 이어 씀
    public static void writeReleaseSeatHoldResult(DataOutputStream output, Optional<BookingErrorCode> error)
            throws IOException {
        boolean success = error.isEmpty();
        output.writeBoolean(success);
        if (!success) {
            output.writeUTF(error.orElseThrow().name());
        }
    }

    // 해제 성공이면 빈 결과를, 실패이면 오류를 읽음
    public static Optional<BookingErrorCode> readReleaseSeatHoldResult(DataInputStream input) throws IOException {
        boolean success = input.readBoolean();
        if (success) {
            return Optional.empty();
        }
        return Optional.of(BookingErrorCode.valueOf(input.readUTF()));
    }

    // 예매 확정을 위한 세션·확보·선택·금액·요청 번호를 순서대로 전송함
    public static void writeCreateBookingRequest(DataOutputStream output, CreateBookingRequest request)
            throws IOException {
        writeSessionToken(output, request.sessionToken());
        output.writeLong(request.holdId());
        output.writeLong(request.showtimeId());
        writeAudience(output, request.audience());
        writeSeatIds(output, request.seatIds());
        output.writeUTF(request.paymentMethod().name());
        output.writeInt(request.expectedTotalAmount());
        output.writeUTF(request.requestId() == null ? "" : request.requestId().toString());
    }

    // 좌석 수와 결제수단을 확인하고 예매 확정에 필요한 값을 읽음
    public static CreateBookingRequest readCreateBookingRequest(DataInputStream input) throws IOException {
        String sessionToken = input.readUTF();
        long holdId = input.readLong();
        long showtimeId = input.readLong();
        AudienceCounts audience = readAudience(input);
        List<Long> seatIds = readSeatIds(input, 1);
        PaymentMethod paymentMethod = PaymentMethod.valueOf(input.readUTF());
        int expectedAmount = input.readInt();
        String requestKey = input.readUTF();
        UUID requestId = requestKey.isEmpty() ? null : parseRequestId(requestKey);
        return new CreateBookingRequest(sessionToken, holdId, showtimeId, audience, seatIds,
                paymentMethod, expectedAmount, requestId);
    }

    // 성공이면 예매 상세를 쓰고 금액 변경이나 좌석 충돌이면 해당 오류의 추가 정보를 씀
    public static void writeCreateBookingResult(DataOutputStream output, CreateBookingResult result)
            throws IOException {
        boolean success = result.success();
        output.writeBoolean(success);
        if (success) {
            writeBookingDetail(output, result.booking());
            return;
        }
        BookingErrorCode error = result.errorCode();
        output.writeUTF(error.name());
        switch (error) {
            case PRICE_CHANGED -> writePriceQuote(output, result.updatedQuote());
            case SEAT_CONFLICT -> writeSeatIds(output, result.conflictSeatIds());
            default -> {
                // 나머지 오류는 오류 코드만 전송함
            }
        }
    }

    // 예매 확정 응답의 오류 코드에 맞는 추가 정보만 읽음
    public static CreateBookingResult readCreateBookingResult(DataInputStream input) throws IOException {
        boolean success = input.readBoolean();
        if (success) {
            return CreateBookingResult.success(readBookingDetail(input));
        }
        BookingErrorCode error = BookingErrorCode.valueOf(input.readUTF());
        return switch (error) {
            case PRICE_CHANGED -> CreateBookingResult.priceChanged(readPriceQuote(input));
            case SEAT_CONFLICT -> CreateBookingResult.seatConflict(readSeatIds(input, 1));
            default -> CreateBookingResult.failure(error);
        };
    }

    // 예매 결과를 확인할 세션과 요청 번호를 전송함
    public static void writeBookingAttemptRequest(DataOutputStream output, String sessionToken, String requestId)
            throws IOException {
        writeSessionToken(output, sessionToken);
        output.writeUTF(requestId);
    }

    // 결과 조회는 빈 번호를 허용하지 않고 UUID 형식을 확인함
    public static BookingAttemptQuery readBookingAttemptRequest(DataInputStream input) throws IOException {
        String sessionToken = input.readUTF();
        return new BookingAttemptQuery(sessionToken, parseRequestId(input.readUTF()));
    }

    // 조회 성공 여부와 확인 상태를 보내고 예매가 있으면 상세를 이어 씀
    public static void writeBookingAttemptResult(DataOutputStream output, BookingAttemptResult result)
            throws IOException {
        boolean failed = result.status() == BookingAttemptResult.Status.FAILED;
        output.writeBoolean(!failed);
        if (failed) {
            output.writeUTF(result.errorCode().name());
            return;
        }
        output.writeUTF(result.status().name());
        boolean confirmed = result.status() == BookingAttemptResult.Status.CONFIRMED;
        if (confirmed) {
            writeBookingDetail(output, result.booking());
        }
    }

    // 결과 미확인 상태와 조회 오류를 구분해 읽음
    public static BookingAttemptResult readBookingAttemptResult(DataInputStream input) throws IOException {
        boolean success = input.readBoolean();
        if (!success) {
            return BookingAttemptResult.failure(BookingErrorCode.valueOf(input.readUTF()));
        }
        BookingAttemptResult.Status status = BookingAttemptResult.Status.valueOf(input.readUTF());
        return switch (status) {
            case CONFIRMED -> BookingAttemptResult.confirmed(readBookingDetail(input));
            case NOT_CONFIRMED -> BookingAttemptResult.notConfirmed();
            case FAILED -> throw new IllegalArgumentException("결제 요청 조회 응답의 상태가 올바르지 않습니다.");
        };
    }

    // 목록 요청에는 로그인 세션만 전송함
    public static void writeMyBookingsRequest(DataOutputStream output, String sessionToken) throws IOException {
        writeSessionToken(output, sessionToken);
    }

    // 목록을 요청한 세션을 읽음
    public static String readMyBookingsRequest(DataInputStream input) throws IOException {
        return input.readUTF();
    }

    // 상세 조회와 전체 취소 요청을 같은 순서로 전송함
    public static void writeBookingNumberRequest(DataOutputStream output, String sessionToken, String bookingNumber)
            throws IOException {
        writeSessionToken(output, sessionToken);
        output.writeUTF(bookingNumber);
    }

    // 상세 조회와 전체 취소 요청의 세션과 예매번호를 읽음
    public static BookingNumberQuery readBookingNumberRequest(DataInputStream input) throws IOException {
        return new BookingNumberQuery(input.readUTF(), input.readUTF());
    }

    // 목록 조회의 성공 여부와 예매 요약 목록 또는 오류를 전송함
    public static void writeMyBookingsResult(DataOutputStream output, MyBookingsResult result) throws IOException {
        boolean success = result.success();
        output.writeBoolean(success);
        if (!success) {
            output.writeUTF(result.errorCode().name());
            return;
        }
        output.writeInt(result.bookings().size());
        for (BookingSummary summary : result.bookings()) {
            writeBookingSummary(output, summary);
        }
    }

    // 조회 성공 후 0건을 포함한 예매 목록을 읽고 조회 오류와 구분함
    public static MyBookingsResult readMyBookingsResult(DataInputStream input) throws IOException {
        boolean success = input.readBoolean();
        if (!success) {
            return MyBookingsResult.failure(BookingErrorCode.valueOf(input.readUTF()));
        }

        int count = input.readInt();
        boolean invalidCount = count < 0;
        if (invalidCount) {
            throw new IllegalArgumentException("예매 목록 건수가 올바르지 않습니다.");
        }

        // 받은 건수로 배열을 선할당하지 않고 읽은 항목만 목록에 넣음
        List<BookingSummary> bookings = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            bookings.add(readBookingSummary(input));
        }
        return MyBookingsResult.success(bookings);
    }

    // 결제 확정과 같은 형식으로 상세 조회의 결과를 전송함
    public static void writeMyBookingResult(DataOutputStream output, BookingDetailResult result) throws IOException {
        writeBookingDetailResponse(output, result.booking(), result.errorCode());
    }

    // 본인 예매 상세 조회의 성공 데이터 또는 오류를 읽음
    public static BookingDetailResult readMyBookingResult(DataInputStream input) throws IOException {
        boolean success = input.readBoolean();
        if (!success) {
            return BookingDetailResult.failure(BookingErrorCode.valueOf(input.readUTF()));
        }
        return BookingDetailResult.success(readBookingDetail(input));
    }

    // 전체 취소의 결과로 취소된 예매 상세 또는 오류를 전송함
    public static void writeCancelBookingResult(DataOutputStream output, CancelBookingResult result) throws IOException {
        writeBookingDetailResponse(output, result.booking(), result.errorCode());
    }

    // 전체 취소 결과와 성공 시 취소 상태가 담긴 예매 상세를 읽음
    public static CancelBookingResult readCancelBookingResult(DataInputStream input) throws IOException {
        boolean success = input.readBoolean();
        if (!success) {
            return CancelBookingResult.failure(BookingErrorCode.valueOf(input.readUTF()));
        }
        return CancelBookingResult.success(readBookingDetail(input));
    }

    // 상세 조회와 전체 취소에서 성공 여부 다음에 상세 또는 오류를 씀
    private static void writeBookingDetailResponse(DataOutputStream output, BookingDetail booking,
                                                   BookingErrorCode errorCode) throws IOException {
        boolean success = errorCode == null;
        output.writeBoolean(success);
        if (success) {
            writeBookingDetail(output, booking);
        } else {
            output.writeUTF(errorCode.name());
        }
    }

    // 예매 상세에는 공통 요약 다음에 결제와 관람등급·상영시간을 씀
    private static void writeBookingDetail(DataOutputStream output, BookingDetail detail) throws IOException {
        writeBookingSummary(output, detail.summary());
        output.writeUTF(detail.rating());
        output.writeInt(detail.runtimeMinutes());
        output.writeUTF(detail.paymentMethod().name());
        writePriceQuote(output, detail.priceQuote());
    }

    // 목록과 상세에서 예매번호·회차·인원·좌석·상태를 같은 순서로 씀
    private static void writeBookingSummary(DataOutputStream output, BookingSummary summary) throws IOException {
        output.writeUTF(summary.bookingNumber());
        output.writeLong(summary.showtimeId());
        output.writeUTF(summary.movieTitle());
        output.writeUTF(summary.auditoriumName());
        output.writeUTF(summary.startsAt().toString());
        writeAudience(output, summary.audience());
        output.writeInt(summary.seats().size());
        for (BookedSeat seat : summary.seats()) {
            output.writeLong(seat.seatId());
            output.writeUTF(seat.seatName());
        }
        output.writeUTF(summary.bookedAt().toString());
        output.writeUTF(summary.status().name());
    }

    // 공통 예매 요약과 상세에만 있는 관람등급·상영시간·결제 정보를 복원함
    private static BookingDetail readBookingDetail(DataInputStream input) throws IOException {
        BookingSummary summary = readBookingSummary(input);
        String rating = input.readUTF();
        int runtimeMinutes = input.readInt();
        PaymentMethod paymentMethod = PaymentMethod.valueOf(input.readUTF());
        return new BookingDetail(summary, rating, runtimeMinutes, paymentMethod, readPriceQuote(input));
    }

    // 목록과 상세에 같은 형태로 담긴 관람 정보와 예매 상태를 복원함
    private static BookingSummary readBookingSummary(DataInputStream input) throws IOException {
        String bookingNumber = input.readUTF();
        long showtimeId = input.readLong();
        String movieTitle = input.readUTF();
        String auditoriumName = input.readUTF();
        LocalDateTime startsAt = LocalDateTime.parse(input.readUTF());
        AudienceCounts audience = readAudience(input);
        int seatCount = readSeatCount(input, 1);
        List<BookedSeat> seats = new ArrayList<>(seatCount);
        for (int i = 0; i < seatCount; i++) {
            seats.add(new BookedSeat(input.readLong(), input.readUTF()));
        }
        LocalDateTime bookedAt = LocalDateTime.parse(input.readUTF());
        BookingStatus status = BookingStatus.valueOf(input.readUTF());
        return new BookingSummary(bookingNumber, showtimeId, movieTitle, auditoriumName, startsAt,
                audience, seats, bookedAt, status);
    }

    // 세션이 없는 요청도 서버가 인증 오류로 응답할 수 있게 빈 문자열로 씀
    private static void writeSessionToken(DataOutputStream output, String sessionToken) throws IOException {
        output.writeUTF(sessionToken == null ? "" : sessionToken);
    }

    // 인원 유형을 일반·청소년·경로·우대 순서로 씀
    private static void writeAudience(DataOutputStream output, AudienceCounts audience) throws IOException {
        output.writeInt(audience.general());
        output.writeInt(audience.youth());
        output.writeInt(audience.senior());
        output.writeInt(audience.preferential());
    }

    // 공통 전송 순서대로 유형별 인원을 읽음
    private static AudienceCounts readAudience(DataInputStream input) throws IOException {
        return new AudienceCounts(input.readInt(), input.readInt(), input.readInt(), input.readInt());
    }

    // 좌석 수를 먼저 써 수신자가 몇 개의 좌석 번호를 읽을지 알게 함
    private static void writeSeatIds(DataOutputStream output, List<Long> seatIds) throws IOException {
        output.writeInt(seatIds.size());
        for (long seatId : seatIds) {
            output.writeLong(seatId);
        }
    }

    // 좌석 수가 허용된 범위에 있을 때만 좌석 번호를 읽음
    private static List<Long> readSeatIds(DataInputStream input, int minCount) throws IOException {
        int count = readSeatCount(input, minCount);
        List<Long> seatIds = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            seatIds.add(input.readLong());
        }
        return seatIds;
    }

    // 목록을 할당하기 전에 각 요청·응답에 맞는 좌석 개수인지 확인함
    private static int readSeatCount(DataInputStream input, int minCount) throws IOException {
        int count = input.readInt();
        boolean invalidCount = count < minCount || count > SeatHoldRequest.MAX_SEATS;
        if (invalidCount) {
            throw new IllegalArgumentException("전송된 좌석 개수가 허용된 범위를 벗어났습니다.");
        }
        return count;
    }

    // UUID 파서가 허용하는 축약 표기를 제외하고 표준 요청 번호 형식을 확인함
    private static UUID parseRequestId(String value) {
        UUID requestId = UUID.fromString(value);
        boolean invalidFormat = !requestId.toString().equalsIgnoreCase(value);
        if (invalidFormat) {
            throw new IllegalArgumentException("결제 요청 번호는 UUID 형식이어야 합니다.");
        }
        return requestId;
    }
}
