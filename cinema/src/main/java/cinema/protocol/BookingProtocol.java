package cinema.protocol;

import cinema.dto.booking.AudienceCounts;
import cinema.dto.booking.BookingErrorCode;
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

// 견적과 좌석 확보·해제의 소켓 전송 순서를 정함
public final class BookingProtocol {
    public static final String GET_QUOTE = "GET_QUOTE";
    public static final String HOLD_SEATS = "HOLD_SEATS";
    public static final String RELEASE_SEAT_HOLD = "RELEASE_SEAT_HOLD";

    private BookingProtocol() {}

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
}
