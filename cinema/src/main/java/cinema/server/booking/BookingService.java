package cinema.server.booking;

import cinema.dto.booking.BookingAttemptResult;
import cinema.dto.booking.BookingDetailResult;
import cinema.dto.booking.BookingDetail;
import cinema.dto.booking.BookingDetail.BookedSeat;
import cinema.dto.booking.BookingDetail.BookingStatus;
import cinema.dto.booking.BookingDetail.BookingSummary;
import cinema.dto.booking.BookingErrorCode;
import cinema.dto.booking.CancelBookingResult;
import cinema.dto.booking.CreateBookingRequest;
import cinema.dto.booking.CreateBookingResult;
import cinema.dto.booking.MyBookingsResult;
import cinema.dto.booking.PriceQuote;
import cinema.server.auth.AuthService;
import cinema.server.booking.BookingDao.BookingHeader;
import cinema.server.booking.BookingDao.BookingRow;
import cinema.server.booking.BookingDao.SavedBooking;
import cinema.server.booking.BookingDao.SeatRow;
import cinema.server.booking.BookingDao.ShowtimeDetails;
import cinema.server.db.DbConnection;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;

// 로그인한 회원의 예매 가능 여부를 판단하고 확정·조회·취소와 결제 처리 순서를 관리함
final class BookingService {
    private static final int MAX_BOOKING_NUMBER_LENGTH = 40;
    private final AuthService authService;
    private final QuoteCalculator calculator = new QuoteCalculator();
    private final MockPaymentService payments;

    // 서버가 발급한 로그인 세션과 기본 모의 결제 서비스를 사용함
    BookingService(AuthService authService) {
        this(authService, new MockPaymentService());
    }

    // 결제 거절 상황도 같은 예매 절차로 검증할 수 있도록 승인 서비스를 전달받음
    BookingService(AuthService authService, MockPaymentService payments) {
        this.authService = authService;
        this.payments = payments;
    }

    // 세션에서 확인한 회원의 결제 요청만 검증하고 예매와 좌석을 함께 저장함
    CreateBookingResult createBooking(CreateBookingRequest request) {
        boolean missingRequest = request == null;
        if (missingRequest) {
            return CreateBookingResult.failure(BookingErrorCode.INVALID_INPUT);
        }
        OptionalLong member = authService.findSessionMember(request.sessionToken());
        boolean sessionMissing = member.isEmpty();
        if (sessionMissing) {
            return CreateBookingResult.failure(BookingErrorCode.SESSION_EXPIRED);
        }

        // 재전송 여부를 확인할 수 있도록 결제 요청 번호까지 검증함
        boolean invalidRequest = !request.isValid() || request.requestId() == null;
        if (invalidRequest) {
            return CreateBookingResult.failure(BookingErrorCode.INVALID_INPUT);
        }

        try (Connection connection = DbConnection.open()) {
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            connection.setAutoCommit(false);
            try {
                CreateBookingResult result = createWithinTransaction(connection, member.orElseThrow(), request);
                boolean saved = result.success();
                if (saved) {
                    connection.commit();
                } else {
                    connection.rollback();
                }
                return result;
            } catch (SQLException | RuntimeException error) {
                DbConnection.rollbackAfterFailure(connection, error);
                throw error;
            }
        } catch (SQLException | IllegalStateException error) {
            System.err.println("예매를 확정하지 못했습니다.");
            return CreateBookingResult.failure(BookingErrorCode.SERVER_ERROR);
        }
    }

    // 회원·회차를 확보와 같은 순서로 잠그고 검증·승인·저장을 이어서 처리함
    private CreateBookingResult createWithinTransaction(
            Connection connection, long memberId, CreateBookingRequest request
    ) throws SQLException {
        boolean hasMember = SeatHoldDao.lockMember(connection, memberId);
        if (!hasMember) {
            return CreateBookingResult.failure(BookingErrorCode.SESSION_EXPIRED);
        }

        // 회원 잠금으로 중복 요청을 순서대로 처리하고 만료 검사 전에 최초 성공 결과를 확인함
        SavedBooking saved = BookingDao.findSavedBooking(connection, memberId, request.requestId());
        boolean alreadyConfirmed = saved != null;
        if (alreadyConfirmed) {
            boolean requestChanged = !matchesSavedRequest(saved, request);
            if (requestChanged) {
                return CreateBookingResult.failure(BookingErrorCode.INVALID_INPUT);
            }
            return CreateBookingResult.success(toDetail(saved));
        }

        SeatHoldDao.Screening screening = SeatHoldDao.lockScreening(connection, request.showtimeId());
        boolean missingScreening = screening == null;
        if (missingScreening) {
            return CreateBookingResult.failure(BookingErrorCode.SHOWTIME_NOT_FOUND);
        }

        ShowtimeDetails showtime = BookingDao.findShowingDetails(connection, request.showtimeId());
        boolean movieEnded = showtime == null;
        if (movieEnded) {
            return CreateBookingResult.failure(BookingErrorCode.SHOWTIME_NOT_FOUND);
        }
        LocalDateTime now = showtime.now();
        boolean closed = !screening.startsAt().isAfter(now);
        if (closed) {
            return CreateBookingResult.failure(BookingErrorCode.SHOWTIME_CLOSED);
        }

        SeatHoldDao.Hold hold = SeatHoldDao.findOwnedHold(connection, memberId, request.holdId());
        boolean unusableHold = hold == null || hold.released() || hold.confirmed();
        if (unusableHold) {
            return CreateBookingResult.failure(BookingErrorCode.HOLD_NOT_FOUND);
        }
        boolean expired = !hold.expiresAt().isAfter(now);
        if (expired) {
            return CreateBookingResult.failure(BookingErrorCode.HOLD_EXPIRED);
        }
        String seatKey = SeatHoldDao.seatKey(request.seatIds());
        boolean changedSelection = !hold.matches(request.showtimeId(), request.audience(), seatKey);
        if (changedSelection) {
            return CreateBookingResult.failure(BookingErrorCode.INVALID_INPUT);
        }

        List<SeatRow> seats = BookingDao.findHeldSeats(connection, request, screening.auditoriumId(), now);
        List<Long> heldSeatIds = seats.stream().map(SeatRow::seatId).toList();

        // 요청 좌석 중 본인의 holdId로 확정할 수 없는 좌석을 충돌로 분류함
        // 해당 좌석의 유효한 임시 점유가 없거나 다른 holdId에 속하는 경우를 포함함
        List<Long> conflicts = new ArrayList<>();
        for (long seatId : request.seatIds()) {
            boolean seatNotHeld = !heldSeatIds.contains(seatId);
            if (seatNotHeld) {
                conflicts.add(seatId);
            }
        }

        boolean hasConflicts = !conflicts.isEmpty();
        if (hasConflicts) {
            return CreateBookingResult.seatConflict(conflicts);
        }

        // 서버에서 요금을 다시 계산하고 고객이 확인한 금액과 같을 때만 승인을 요청함
        PriceQuote price = calculator.calculate(request.audience(), screening.startsAt());
        boolean priceChanged = price.totalAmount() != request.expectedTotalAmount();
        if (priceChanged) {
            return CreateBookingResult.priceChanged(price);
        }
        boolean approved = payments.approve(request.paymentMethod());
        if (!approved) {
            return CreateBookingResult.failure(BookingErrorCode.PAYMENT_DECLINED);
        }

        String bookingNumber = "B-" + UUID.randomUUID();
        long bookingId = BookingDao.insertBooking(connection, memberId, request, bookingNumber, price, now);
        BookingDao.insertSeats(connection, bookingId, seats);
        int confirmedCount = BookingDao.confirmSeats(connection, request);
        boolean incomplete = confirmedCount != seats.size();
        if (incomplete) {
            // 저장 중 확보가 만료된 경우 일부만 확정되지 않도록 전체 변경을 취소함
            return CreateBookingResult.seatConflict(request.seatIds());
        }

        // 방금 저장한 값으로 재조회 없이 예매 내역과 같은 형식의 상세를 생성함
        var header = new BookingHeader(bookingNumber, request.showtimeId(), showtime.title(),
                showtime.auditoriumName(), screening.startsAt(), request.audience(), now, BookingStatus.ACTIVE);
        var confirmed = new SavedBooking(bookingId, request.holdId(), new BookingRow(header, seats),
                showtime.rating(), showtime.runtimeMinutes(), request.paymentMethod(), price);
        return CreateBookingResult.success(toDetail(confirmed));
    }

    // 최초 확정·재요청·상세 조회·취소 모두 예매 당시의 금액과 결제수단을 그대로 전달함
    private static BookingDetail toDetail(SavedBooking saved) {
        return new BookingDetail(toSummary(saved.booking()), saved.rating(), saved.runtimeMinutes(),
                saved.paymentMethod(), saved.price());
    }

    // 목록과 상세에서 같은 예매번호와 좌석 표시 순서를 사용함
    private static BookingSummary toSummary(BookingRow booking) {
        BookingHeader header = booking.header();
        List<BookedSeat> seats = new ArrayList<>();
        for (SeatRow seat : booking.seats()) {
            seats.add(new BookedSeat(seat.seatId(), seat.seatName()));
        }
        return new BookingSummary(header.bookingNumber(), header.showtimeId(), header.title(),
                header.auditoriumName(), header.startsAt(), header.audience(), seats, header.bookedAt(), header.status());
    }

    // 같은 요청 번호로 다른 내용이 들어오면 새 결제로 처리되지 않도록 저장값과 비교함
    private static boolean matchesSavedRequest(SavedBooking saved, CreateBookingRequest request) {
        BookingRow booking = saved.booking();
        BookingHeader header = booking.header();
        boolean sameHoldAndShowtime = saved.holdId() == request.holdId() && header.showtimeId() == request.showtimeId();
        boolean sameAudience = header.audience().equals(request.audience());
        List<Long> bookedSeatIds = booking.seats().stream().map(SeatRow::seatId).toList();
        boolean sameSeats = SeatHoldDao.seatKey(bookedSeatIds).equals(SeatHoldDao.seatKey(request.seatIds()));
        boolean sameMethod = saved.paymentMethod() == request.paymentMethod();
        boolean sameAmount = saved.price().totalAmount() == request.expectedTotalAmount();
        return sameHoldAndShowtime && sameAudience && sameSeats && sameMethod && sameAmount;
    }

    // 통신이 끊겨 다시 조회한 요청은 최초 결제 결과가 저장됐는지 확인함
    BookingAttemptResult findBookingAttempt(String sessionToken, UUID requestId) {
        OptionalLong member = authService.findSessionMember(sessionToken);
        boolean sessionMissing = member.isEmpty();
        if (sessionMissing) {
            return BookingAttemptResult.failure(BookingErrorCode.SESSION_EXPIRED);
        }
        boolean missingRequestId = requestId == null;
        if (missingRequestId) {
            return BookingAttemptResult.failure(BookingErrorCode.INVALID_INPUT);
        }

        try (Connection connection = DbConnection.open()) {
            SavedBooking saved = BookingDao.findSavedBooking(connection, member.orElseThrow(), requestId);
            boolean notConfirmed = saved == null;
            if (notConfirmed) {
                return BookingAttemptResult.notConfirmed();
            }
            return BookingAttemptResult.confirmed(toDetail(saved));
        } catch (SQLException | IllegalStateException error) {
            System.err.println("결제 요청 결과를 조회하지 못했습니다.");
            return BookingAttemptResult.failure(BookingErrorCode.SERVER_ERROR);
        }
    }

    // 로그인한 회원의 내역만 조회하고 예매가 없으면 빈 목록으로 응답함
    MyBookingsResult listMyBookings(String sessionToken) {
        OptionalLong member = authService.findSessionMember(sessionToken);
        boolean sessionMissing = member.isEmpty();
        if (sessionMissing) {
            return MyBookingsResult.failure(BookingErrorCode.SESSION_EXPIRED);
        }
        try (Connection connection = DbConnection.open()) {
            List<BookingSummary> bookings = new ArrayList<>();
            for (BookingRow booking : BookingDao.listMyBookings(connection, member.orElseThrow())) {
                bookings.add(toSummary(booking));
            }
            return MyBookingsResult.success(bookings);
        } catch (SQLException | IllegalStateException error) {
            System.err.println("예매 목록을 조회하지 못했습니다.");
            return MyBookingsResult.failure(BookingErrorCode.SERVER_ERROR);
        }
    }

    // 본인 예매만 상세 조회하고 다른 회원의 예매는 존재 여부를 노출하지 않도록 처리함
    BookingDetailResult getMyBooking(String sessionToken, String bookingNumber) {
        OptionalLong member = authService.findSessionMember(sessionToken);
        boolean sessionMissing = member.isEmpty();
        if (sessionMissing) {
            return BookingDetailResult.failure(BookingErrorCode.SESSION_EXPIRED);
        }
        boolean invalidBookingNumber = isInvalidBookingNumber(bookingNumber);
        if (invalidBookingNumber) {
            return BookingDetailResult.failure(BookingErrorCode.INVALID_INPUT);
        }

        try (Connection connection = DbConnection.open()) {
            SavedBooking saved = BookingDao.findBookingByNumber(connection, member.orElseThrow(), bookingNumber);
            boolean notFound = saved == null;
            if (notFound) {
                return BookingDetailResult.failure(BookingErrorCode.BOOKING_NOT_FOUND);
            }
            return BookingDetailResult.success(toDetail(saved));
        } catch (SQLException | IllegalStateException error) {
            System.err.println("예매 상세를 조회하지 못했습니다.");
            return BookingDetailResult.failure(BookingErrorCode.SERVER_ERROR);
        }
    }

    // 회원 확인 후 예매 취소와 좌석 해제를 같은 트랜잭션으로 처리함
    CancelBookingResult cancelBooking(String sessionToken, String bookingNumber) {
        OptionalLong member = authService.findSessionMember(sessionToken);
        boolean sessionMissing = member.isEmpty();
        if (sessionMissing) {
            return CancelBookingResult.failure(BookingErrorCode.SESSION_EXPIRED);
        }
        boolean invalidBookingNumber = isInvalidBookingNumber(bookingNumber);
        if (invalidBookingNumber) {
            return CancelBookingResult.failure(BookingErrorCode.INVALID_INPUT);
        }

        try (Connection connection = DbConnection.open()) {
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            connection.setAutoCommit(false);
            try {
                CancelBookingResult result = cancelWithinTransaction(connection, member.orElseThrow(), bookingNumber);
                boolean cancelled = result.success();
                if (cancelled) {
                    connection.commit();
                } else {
                    connection.rollback();
                }
                return result;
            } catch (SQLException | RuntimeException error) {
                DbConnection.rollbackAfterFailure(connection, error);
                throw error;
            }
        } catch (SQLException | IllegalStateException error) {
            System.err.println("예매를 취소하지 못했습니다.");
            return CancelBookingResult.failure(BookingErrorCode.SERVER_ERROR);
        }
    }

    // 예매의 소유권을 확인하고 회원·회차를 확보 및 확정과 같은 순서로 잠금 처리함
    private static CancelBookingResult cancelWithinTransaction(Connection connection, long memberId, String bookingNumber)
            throws SQLException {
        boolean hasMember = SeatHoldDao.lockMember(connection, memberId);
        if (!hasMember) {
            return CancelBookingResult.failure(BookingErrorCode.SESSION_EXPIRED);
        }

        OptionalLong ownedShowtime = BookingDao.findOwnedShowtimeId(connection, memberId, bookingNumber);
        boolean missingBooking = ownedShowtime.isEmpty();
        if (missingBooking) {
            return CancelBookingResult.failure(BookingErrorCode.BOOKING_NOT_FOUND);
        }

        long showtimeId = ownedShowtime.orElseThrow();
        var screening = SeatHoldDao.lockScreening(connection, showtimeId);
        boolean missingScreening = screening == null;
        if (missingScreening) {
            return CancelBookingResult.failure(BookingErrorCode.SHOWTIME_NOT_FOUND);
        }

        // 잠금이 끝난 뒤 최신 상태와 예매 당시 좌석을 확인함
        SavedBooking saved = BookingDao.findBookingByNumber(connection, memberId, bookingNumber);
        boolean bookingDisappeared = saved == null;
        if (bookingDisappeared) {
            return CancelBookingResult.failure(BookingErrorCode.BOOKING_NOT_FOUND);
        }

        BookingRow booking = saved.booking();
        boolean alreadyCancelled = booking.header().status() == BookingStatus.CANCELLED;
        if (alreadyCancelled) {
            // 이전 취소 응답이 끊겨 재요청해도 기존 취소 내역을 반환함
            return CancelBookingResult.success(toDetail(saved));
        }

        // 활성 예매 한 건과 그 예매에 기록된 모든 좌석이 같이 바뀌는지 확인함
        int bookedSeatCount = booking.seats().size();
        boolean missingBookedSeats = bookedSeatCount == 0;
        if (missingBookedSeats) {
            return CancelBookingResult.failure(BookingErrorCode.SERVER_ERROR);
        }

        int updated = BookingDao.markBookingCancelled(connection, saved.bookingId(), memberId);
        boolean changedOneBooking = updated == 1;
        if (!changedOneBooking) {
            return CancelBookingResult.failure(BookingErrorCode.SERVER_ERROR);
        }

        int removed = BookingDao.deleteConfirmedClaims(connection, saved.bookingId(), showtimeId, saved.holdId());
        boolean allSeatsReleased = removed == bookedSeatCount;
        if (!allSeatsReleased) {
            // 좌석 일부만 해제됐으면 호출자가 예매 상태와 좌석을 함께 복구함
            return CancelBookingResult.failure(BookingErrorCode.SERVER_ERROR);
        }

        SavedBooking cancelled = BookingDao.findBookingByNumber(connection, memberId, bookingNumber);
        boolean missingCancelledBooking = cancelled == null;
        if (missingCancelledBooking) {
            return CancelBookingResult.failure(BookingErrorCode.SERVER_ERROR);
        }
        return CancelBookingResult.success(toDetail(cancelled));
    }

    // 상세 조회와 취소에 사용하는 예매번호가 저장 형식에 맞는 기본 길이를 갖는지 검사함
    private static boolean isInvalidBookingNumber(String bookingNumber) {
        return bookingNumber == null || bookingNumber.isBlank()
                || bookingNumber.length() > MAX_BOOKING_NUMBER_LENGTH;
    }
}
