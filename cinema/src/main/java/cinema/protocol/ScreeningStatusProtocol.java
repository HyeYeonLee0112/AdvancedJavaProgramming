package cinema.protocol;

import cinema.dto.admin.AdminErrorCode;
import cinema.dto.admin.ScreeningStatusResult;
import cinema.dto.admin.ScreeningStatusResult.Status;
import cinema.dto.booking.AudienceCounts;
import cinema.dto.movie.SeatInfo;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;

// 관리자 회차 현황의 명령과 응답 순서를 서버와 클라이언트가 공유함
public final class ScreeningStatusProtocol {
    public static final String COMMAND = "ADMIN_GET_SCREENING_BOOKING_STATUS";

    private ScreeningStatusProtocol() {}

    // 성공한 경우에만 회차 정보, 유형별 인원, 좌석 목록을 차례로 전송함
    public static void write(DataOutputStream out, ScreeningStatusResult result) throws IOException {
        boolean success = result.success();
        out.writeBoolean(success);
        if (!success) {
            out.writeUTF(result.errorCode().name());
            return;
        }

        var status = result.status();
        out.writeLong(status.screeningId());
        out.writeLong(status.movieId());
        out.writeUTF(status.title());
        out.writeLong(status.hallId());
        out.writeUTF(status.hall());
        out.writeUTF(status.start().toString());
        out.writeUTF(status.end().toString());
        var confirmed = status.confirmed();
        out.writeInt(confirmed.general());
        out.writeInt(confirmed.youth());
        out.writeInt(confirmed.senior());
        out.writeInt(confirmed.preferential());
        out.writeInt(status.totalSeats());
        for (var seat : status.seats()) {
            MovieProtocol.writeSeat(out, seat);
        }
    }

    // 고객용 좌석 전송 형식을 재사용해 좌석 번호와 상태를 같은 방식으로 복원함
    public static ScreeningStatusResult read(DataInputStream in) throws IOException {
        boolean success = in.readBoolean();
        if (!success) {
            return ScreeningStatusResult.failure(AdminErrorCode.valueOf(in.readUTF()));
        }

        long screeningId = in.readLong();
        long movieId = in.readLong();
        String title = in.readUTF();
        long hallId = in.readLong();
        String hall = in.readUTF();
        var start = LocalDateTime.parse(in.readUTF());
        var end = LocalDateTime.parse(in.readUTF());
        // 한 회차의 전체 인원이므로 한 건의 예매에 적용하는 6명 제한을 검사하지 않음
        var confirmed = new AudienceCounts(in.readInt(), in.readInt(), in.readInt(), in.readInt());
        int count = in.readInt();
        boolean invalidCount = count <= 0;
        if (invalidCount) {
            throw new IllegalArgumentException("회차의 좌석 수가 올바르지 않습니다.");
        }
        var seats = new ArrayList<SeatInfo>();
        for (int i = 0; i < count; i++) {
            seats.add(MovieProtocol.readSeat(in));
        }
        var status = new Status(screeningId, movieId, title, hallId, hall, start, end, confirmed, seats);
        return new ScreeningStatusResult(null, status);
    }
}
