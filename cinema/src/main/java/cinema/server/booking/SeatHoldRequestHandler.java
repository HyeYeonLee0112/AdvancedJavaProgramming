package cinema.server.booking;

import cinema.dto.booking.SeatHoldErrorCode;
import cinema.dto.booking.SeatHoldRequest;
import cinema.dto.booking.SeatHoldResult;
import cinema.protocol.BookingProtocol;
import cinema.server.auth.AuthService;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.sql.SQLException;
import java.util.OptionalLong;

// 로그인 세션을 확인하고 DB에 좌석 묶음을 확보한 결과를 응답함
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
