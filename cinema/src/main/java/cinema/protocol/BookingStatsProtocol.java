package cinema.protocol;

import cinema.dto.admin.AdminErrorCode;
import cinema.dto.admin.BookingStatsResult;
import cinema.dto.admin.BookingStatsResult.Counts;
import cinema.dto.admin.BookingStatsResult.MovieRow;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;

// 관리자 통계 조회 명령과 영화별 집계의 전송 순서를 서버와 클라이언트가 공유함
public final class BookingStatsProtocol {
    public static final String COMMAND = "ADMIN_GET_BOOKING_STATS";

    private BookingStatsProtocol() {}

    // 조회에 실패하면 오류 코드만 보내고 성공하면 영화 수와 영화별 통계를 차례로 전송함
    public static void write(DataOutputStream out, BookingStatsResult result) throws IOException {
        boolean success = result.success();
        out.writeBoolean(success);
        if (!success) {
            out.writeUTF(result.errorCode().name());
            return;
        }

        // 전체 합계는 클라이언트에서 같은 목록으로 계산하므로 영화별 수치만 전송함
        out.writeInt(result.movies().size());
        for (MovieRow movie : result.movies()) {
            out.writeLong(movie.movieId());
            out.writeUTF(movie.title());
            var counts = movie.counts();
            out.writeLong(counts.audience());
            out.writeLong(counts.activeBookings());
            out.writeLong(counts.activePeople());
            out.writeLong(counts.cancellations());
        }
    }

    // 서버가 정렬한 순서를 유지하고 인원과 건수를 모두 long으로 복원함
    public static BookingStatsResult read(DataInputStream in) throws IOException {
        boolean success = in.readBoolean();
        if (!success) {
            return BookingStatsResult.failure(AdminErrorCode.valueOf(in.readUTF()));
        }

        int count = in.readInt();
        // 영화가 없는 경우는 0건으로 허용하고 잘못 전달된 음수는 오류로 처리함
        boolean invalidCount = count < 0;
        if (invalidCount) {
            throw new IllegalArgumentException("통계의 영화 수가 올바르지 않습니다.");
        }

        var movies = new ArrayList<MovieRow>();
        for (int i = 0; i < count; i++) {
            long movieId = in.readLong();
            String title = in.readUTF();
            var counts = new Counts(in.readLong(), in.readLong(), in.readLong(), in.readLong());
            movies.add(new MovieRow(movieId, title, counts));
        }
        return new BookingStatsResult(null, movies);
    }
}
