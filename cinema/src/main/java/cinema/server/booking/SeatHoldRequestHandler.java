package cinema.server.booking;

import cinema.dto.booking.BookingErrorCode;
import cinema.dto.booking.ReleaseSeatHoldRequest;
import cinema.dto.booking.SeatHoldErrorCode;
import cinema.dto.booking.SeatHoldRequest;
import cinema.dto.booking.SeatHoldResult;
import cinema.protocol.BookingProtocol;
import cinema.server.auth.AuthService;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.sql.SQLException;
import java.util.Optional;
import java.util.OptionalLong;

// 로그인 세션을 확인하고 좌석 확보 또는 해제를 DB 처리에 전달함
public final class SeatHoldRequestHandler {
    private static final int DEFAULT_HOLD_SECONDS = 300;
    private final AuthService authService;
    private final SeatHoldDao holds = new SeatHoldDao();
    private final int holdSeconds;

    // 로그인 요청과 같은 인증 서비스를 사용하고 서버의 확보 시간을 설정함
    public SeatHoldRequestHandler(AuthService authService) {
        this.authService = authService;
        this.holdSeconds = configuredHoldSeconds();
    }

    // 소켓에서 확보 해제 요청을 읽고 세션 검증을 거친 처리 결과를 전송함
    public void releaseSeatHold(DataInputStream input, DataOutputStream output) throws IOException {
        ReleaseSeatHoldRequest request = BookingProtocol.readReleaseSeatHoldRequest(input);
        Optional<BookingErrorCode> result = releaseSeatHold(request);
        BookingProtocol.writeReleaseSeatHoldResult(output, result);
    }

    // 로그인한 회원의 확보를 해제하고 실패한 경우에만 오류를 반환함
    public Optional<BookingErrorCode> releaseSeatHold(ReleaseSeatHoldRequest request) {
        boolean invalidRequest = request == null || request.holdId() <= 0;
        if (invalidRequest) {
            return Optional.of(BookingErrorCode.INVALID_INPUT);
        }
        OptionalLong member = authService.findSessionMember(request.sessionToken());
        boolean sessionMissing = member.isEmpty();
        if (sessionMissing) {
            return Optional.of(BookingErrorCode.SESSION_EXPIRED);
        }
        try {
            return holds.release(member.orElseThrow(), request.holdId());
        } catch (SQLException | IllegalStateException error) {
            System.err.println("좌석 임시 확보를 해제하지 못했습니다.");
            return Optional.of(BookingErrorCode.SERVER_ERROR);
        }
    }

    // 요청 형식을 검사하고 로그인한 회원의 좌석을 확보함
    public void holdSeats(DataInputStream input, DataOutputStream output) throws IOException {
        SeatHoldRequest request;
        try {
            request = BookingProtocol.readSeatHoldRequest(input);
        } catch (IllegalArgumentException error) {
            BookingProtocol.writeSeatHoldResult(output, SeatHoldResult.failure(SeatHoldErrorCode.INVALID_INPUT));
            return;
        }
        SeatHoldResult result = holdSeats(request);
        BookingProtocol.writeSeatHoldResult(output, result);
    }

    // 세션과 선택값을 확인한 뒤 DB에 확보를 맡김
    private SeatHoldResult holdSeats(SeatHoldRequest request) {
        boolean invalidRequest = !request.isValid();
        if (invalidRequest) {
            return SeatHoldResult.failure(SeatHoldErrorCode.INVALID_INPUT);
        }
        OptionalLong member = authService.findSessionMember(request.sessionToken());
        boolean sessionMissing = member.isEmpty();
        if (sessionMissing) {
            return SeatHoldResult.failure(SeatHoldErrorCode.SESSION_EXPIRED);
        }
        try {
            return holds.hold(member.orElseThrow(), request, holdSeconds);
        } catch (SQLException | IllegalStateException error) {
            System.err.println("좌석 임시 확보를 저장하지 못했습니다.");
            return SeatHoldResult.failure(SeatHoldErrorCode.SERVER_ERROR);
        }
    }

    // 환경 변수에서 양수 초 단위 제한을 읽고 설정이 없으면 5분을 사용함
    private static int configuredHoldSeconds() {
        String configured = System.getenv("CINEMA_SEAT_HOLD_SECONDS");
        boolean missing = configured == null || configured.isBlank();
        if (missing) {
            return DEFAULT_HOLD_SECONDS;
        }
        int seconds = Integer.parseInt(configured.strip());
        boolean invalid = seconds <= 0;
        if (invalid) {
            throw new IllegalArgumentException("CINEMA_SEAT_HOLD_SECONDS는 양수여야 합니다.");
        }
        return seconds;
    }
}
