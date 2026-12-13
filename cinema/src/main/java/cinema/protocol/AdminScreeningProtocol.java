package cinema.protocol;

import cinema.dto.admin.AdminErrorCode;
import cinema.dto.admin.ScreeningCard;
import cinema.dto.admin.ScreeningEdit;
import cinema.dto.admin.ScreeningResult;
import cinema.dto.admin.ScreeningResult.Hall;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

// 관리자 상영 편성 명령과 편집 입력, 상영관 및 회차 목록의 전송 순서를 정의함
public final class AdminScreeningProtocol {
    public static final String LIST = "ADMIN_LIST_SCREENINGS";
    public static final String CREATE = "ADMIN_CREATE_SCREENING";
    public static final String UPDATE = "ADMIN_UPDATE_SCREENING";
    public static final String DELETE = "ADMIN_DELETE_SCREENING";

    private AdminScreeningProtocol() {}

    // 추가할 영화 번호 또는 수정할 회차 번호 뒤에 배치할 관과 시작 일시, 편집 방식을 전송함
    public static void writeEdit(DataOutputStream out, ScreeningEdit edit) throws IOException {
        out.writeLong(edit.hallId());
        out.writeUTF(edit.start().toString());
        out.writeUTF(edit.mode().name());
    }

    // 추가와 수정에 공통으로 사용하는 편집 값을 전송 순서대로 복원함
    public static ScreeningEdit readEdit(DataInputStream in) throws IOException {
        long hallId = in.readLong();
        LocalDateTime start = LocalDateTime.parse(in.readUTF());
        ScreeningEdit.Mode mode = ScreeningEdit.Mode.valueOf(in.readUTF());
        return new ScreeningEdit(hallId, start, mode);
    }

    // 시간 충돌로 저장이 거절된 경우에도 상대 회차를 표시할 수 있도록 목록까지 전송함
    public static void write(DataOutputStream out, ScreeningResult result) throws IOException {
        out.writeBoolean(result.success());
        out.writeUTF(result.success() ? "" : result.errorCode().name());
        out.writeLong(result.screeningId());
        out.writeInt(result.halls().size());
        for (Hall hall : result.halls()) {
            out.writeLong(hall.id());
            out.writeUTF(hall.name());
        }
        out.writeInt(result.cards().size());
        for (ScreeningCard card : result.cards()) {
            out.writeLong(card.screeningId());
            out.writeLong(card.movieId());
            out.writeUTF(card.title());
            out.writeLong(card.hallId());
            out.writeUTF(card.hallName());
            out.writeUTF(card.start().toString());
            out.writeUTF(card.end().toString());
            out.writeBoolean(card.started());
            out.writeBoolean(card.booked());
        }
    }

    // 조회 성공 시 당일 시간표를, 시간 충돌 시 겹치는 회차 목록을 같은 순서로 복원함
    public static ScreeningResult read(DataInputStream in) throws IOException {
        boolean success = in.readBoolean();
        String errorName = in.readUTF();
        long screeningId = in.readLong();
        boolean inconsistent = success != errorName.isEmpty();
        if (inconsistent) {
            throw new IllegalArgumentException("편성 처리 결과와 오류 코드가 일치하지 않습니다.");
        }

        AdminErrorCode errorCode = success ? null : AdminErrorCode.valueOf(errorName);
        int hallCount = readCount(in);
        List<Hall> halls = new ArrayList<>();
        for (int i = 0; i < hallCount; i++) {
            halls.add(new Hall(in.readLong(), in.readUTF()));
        }
        int cardCount = readCount(in);
        List<ScreeningCard> cards = new ArrayList<>();
        for (int i = 0; i < cardCount; i++) {
            cards.add(new ScreeningCard(
                    in.readLong(), in.readLong(), in.readUTF(), in.readLong(), in.readUTF(),
                    LocalDateTime.parse(in.readUTF()), LocalDateTime.parse(in.readUTF()),
                    in.readBoolean(), in.readBoolean()
            ));
        }
        return new ScreeningResult(errorCode, screeningId, halls, cards);
    }

    // 음수로 전달된 개수를 정상적인 빈 목록으로 처리하지 않도록 검사함
    private static int readCount(DataInputStream in) throws IOException {
        int count = in.readInt();
        boolean invalid = count < 0;
        if (invalid) {
            throw new IllegalArgumentException("잘못된 편성 목록 길이입니다.");
        }
        return count;
    }
}
