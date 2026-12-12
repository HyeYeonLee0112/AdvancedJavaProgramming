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
import java.util.Optional;

// 좌석 확보·해제 요청을 소켓에서 읽고 서비스의 처리 결과를 응답함
public final class SeatHoldRequestHandler {
    private final SeatHoldService service;

    // 로그인에서 발급한 세션을 같은 인증 서비스로 확인하게 함
    public SeatHoldRequestHandler(AuthService authService) {
        this.service = new SeatHoldService(authService);
    }

    // 소켓에서 확보 해제 요청을 읽고 세션 검증을 거친 처리 결과를 전송함
    public void releaseSeatHold(DataInputStream input, DataOutputStream output) throws IOException {
        ReleaseSeatHoldRequest request = BookingProtocol.readReleaseSeatHoldRequest(input);
        Optional<BookingErrorCode> result = releaseSeatHold(request);
        BookingProtocol.writeReleaseSeatHoldResult(output, result);
    }

    // 기존에 요청 객체를 직접 전달하는 호출도 같은 서비스에서 처리함
    public Optional<BookingErrorCode> releaseSeatHold(ReleaseSeatHoldRequest request) {
        return service.releaseSeatHold(request);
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
        SeatHoldResult result = service.holdSeats(request);
        BookingProtocol.writeSeatHoldResult(output, result);
    }
}
