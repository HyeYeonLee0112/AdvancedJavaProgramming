package cinema.protocol;

import cinema.dto.admin.AdminMovieErrorCode;
import cinema.dto.admin.AdminMovieListResult;
import cinema.dto.admin.AdminMovieSaveResult;
import cinema.dto.admin.AdminMovieSummary;
import cinema.dto.admin.RegisterMovieRequest;
import cinema.dto.admin.ScreeningConflict;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

// 관리자 영화 명령과 날짜, 등록 요청, 조회·저장 응답의 전송 순서를 정의함
public final class AdminMovieProtocol {
    public static final String LIST = "ADMIN_LIST_MOVIES";
    public static final String REGISTER = "ADMIN_REGISTER_MOVIE";
    public static final String UPDATE = "ADMIN_UPDATE_END_DATE";
    public static final String RETIRE = "ADMIN_RETIRE_MOVIE";

    private AdminMovieProtocol() {}

    // 날짜를 비우면 빈 문자열로 전송함
    public static void writeDate(DataOutputStream out, LocalDate value) throws IOException {
        out.writeUTF(value == null ? "" : value.toString());
    }

    // 미정인 날짜만 null로 바꾸고 잘못된 날짜는 파싱 오류로 구분함
    public static LocalDate readDate(DataInputStream in) throws IOException {
        String text = in.readUTF();
        return text.isEmpty() ? null : LocalDate.parse(text);
    }

    // 명령과 토큰 뒤에 영화 등록 정보를 기록함
    public static void writeRegistration(DataOutputStream out, RegisterMovieRequest request)
            throws IOException {
        out.writeUTF(request.title());
        out.writeUTF(request.genre());
        out.writeUTF(request.rating());
        out.writeInt(request.runtimeMinutes());
        writeDate(out, request.releaseDate());
        writeDate(out, request.endDate());
        out.writeUTF(request.synopsis());
    }

    // 보낸 순서에 맞춰 등록 요청을 복원함
    public static RegisterMovieRequest readRegistration(DataInputStream in) throws IOException {
        return new RegisterMovieRequest(in.readUTF(), in.readUTF(), in.readUTF(),
                in.readInt(), readDate(in), readDate(in), in.readUTF());
    }

    // 목록 조회는 성공이면 영화 수와 목록을, 실패면 오류 이름만 전송함
    public static void writeList(DataOutputStream out, AdminMovieListResult result) throws IOException {
        out.writeBoolean(result.success());
        boolean failed = !result.success();
        if (failed) {
            out.writeUTF(result.errorCode().name());
            return;
        }
        out.writeInt(result.movies().size());
        for (var movie : result.movies()) {
            out.writeLong(movie.movieId());
            out.writeUTF(movie.title());
            // 영화 등록과 같은 순서로 장르와 관람등급을 쓰고 상영시간은 분 단위 정수로 전송함
            out.writeUTF(movie.genre());
            out.writeUTF(movie.rating());
            out.writeInt(movie.runtimeMinutes());
            writeDate(out, movie.releaseDate());
            writeDate(out, movie.endDate());
            out.writeUTF(movie.status().name());
        }
    }

    // 개수가 0이어도 정상 조회로 복원함
    public static AdminMovieListResult readList(DataInputStream in) throws IOException {
        boolean failed = !in.readBoolean();
        if (failed) {
            return AdminMovieListResult.failure(AdminMovieErrorCode.valueOf(in.readUTF()));
        }
        int count = readCount(in);
        List<AdminMovieSummary> movies = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            long movieId = in.readLong();
            String title = in.readUTF();
            String genre = in.readUTF();
            String rating = in.readUTF();
            int runtimeMinutes = in.readInt();
            movies.add(new AdminMovieSummary(movieId, title, genre, rating, runtimeMinutes,
                    readDate(in), readDate(in), AdminMovieSummary.MovieStatus.valueOf(in.readUTF())));
        }
        return AdminMovieListResult.success(movies);
    }

    // 음수 길이를 정상적인 빈 목록으로 해석하지 않도록 검사함
    private static int readCount(DataInputStream in) throws IOException {
        int count = in.readInt();
        boolean invalid = count < 0;
        if (invalid) {
            throw new IllegalArgumentException("잘못된 목록 길이입니다.");
        }
        return count;
    }

    // 등록과 변경 성공 시 영화 번호만 보내고 충돌이 있을 때만 회차를 기록함
    public static void writeSave(DataOutputStream out, AdminMovieSaveResult result) throws IOException {
        boolean saved = result.success();
        out.writeBoolean(saved);
        if (saved) {
            out.writeLong(result.movieId());
            return;
        }
        out.writeUTF(result.errorCode().name());
        boolean blocked = result.errorCode() == AdminMovieErrorCode.ACTIVE_BOOKINGS;
        if (blocked) {
            out.writeInt(result.conflicts().size());
            for (var item : result.conflicts()) {
                out.writeLong(item.showtimeId());
                out.writeUTF(item.startsAt().toString());
                out.writeUTF(item.auditoriumName());
            }
        }
    }

    // 충돌 외의 실패에는 회차 목록이 오지 않으므로 오류만 읽고 반환함
    public static AdminMovieSaveResult readSave(DataInputStream in) throws IOException {
        boolean saved = in.readBoolean();
        if (saved) {
            return AdminMovieSaveResult.success(in.readLong());
        }
        var error = AdminMovieErrorCode.valueOf(in.readUTF());
        boolean blocked = error == AdminMovieErrorCode.ACTIVE_BOOKINGS;
        if (!blocked) {
            return AdminMovieSaveResult.failure(error);
        }
        int count = readCount(in);
        List<ScreeningConflict> conflicts = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            conflicts.add(new ScreeningConflict(in.readLong(),
                    LocalDateTime.parse(in.readUTF()), in.readUTF()));
        }
        return AdminMovieSaveResult.blocked(conflicts);
    }
}
