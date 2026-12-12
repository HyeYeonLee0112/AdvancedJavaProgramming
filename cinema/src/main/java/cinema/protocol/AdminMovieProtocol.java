package cinema.protocol;

import cinema.dto.admin.RegisterMovieRequest;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.LocalDate;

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
}
