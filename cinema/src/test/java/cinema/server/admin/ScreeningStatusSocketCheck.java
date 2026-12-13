package cinema.server.admin;

import cinema.client.transport.AdminClient;
import cinema.client.transport.SocketAdminClient;
import cinema.client.transport.SocketAuthClient;
import cinema.dto.admin.AdminErrorCode;
import cinema.dto.admin.ScreeningStatusResult.Status;
import cinema.dto.auth.LoginRequest;
import cinema.dto.movie.SeatStatus;

// 별도 테스트 서버에서 선택한 회차의 좌석도와 인원, 로그아웃 후 접근 거절을 검사함
// S13_EMAIL, S13_PASSWORD, SCREENING_ID를 환경 변수로 받고 예매 데이터는 변경하지 않음
public final class ScreeningStatusSocketCheck {
    // 관리자 로그인부터 조회와 로그아웃까지 실제 소켓으로 검사함
    public static void main(String[] args) {
        long id = Long.parseLong(required("SCREENING_ID"));
        var auth = new SocketAuthClient();
        AdminClient api = new SocketAdminClient();
        var login = auth.loginAdmin(new LoginRequest(required("S13_EMAIL"), required("S13_PASSWORD")));
        check(login.success(), "관리자 로그인 " + login.errorCode());
        String token = login.sessionToken();
        try {
            var result = api.getScreeningBookingStatus(token, id);
            check(result.success(), "현황 조회 " + result.errorCode());
            var status = result.status();
            check(status.screeningId() == id, "회차 번호");
            checkSeats(status);

            var invalid = api.getScreeningBookingStatus(token, 0);
            check(invalid.errorCode() == AdminErrorCode.INVALID_INPUT, "회차 번호 0 거절");
        } finally {
            auth.logout(token);
        }
        var rejected = api.getScreeningBookingStatus(token, id);
        check(rejected.errorCode() == AdminErrorCode.SESSION_EXPIRED, "로그아웃 후 차단");
        System.out.println("PASS S15");
    }

    // 48석의 순서와 점유를 직접 세어 확정 인원과 잔여석이 맞는지 확인함
    private static void checkSeats(Status status) {
        check(status.totalSeats() == 48, "상영관 전체 좌석 수");
        int booked = 0;
        int held = 0;
        for (int i = 0; i < status.totalSeats(); i++) {
            var seat = status.seats().get(i);
            String expectedName = Character.toString('A' + i / 8) + (i % 8 + 1);
            check(expectedName.equals(seat.seatName()), "좌석 순서 " + expectedName);
            boolean confirmed = seat.status() == SeatStatus.CONFIRMED;
            boolean temporary = seat.status() == SeatStatus.HELD;
            if (confirmed) {
                booked++;
            } else if (temporary) {
                held++;
            }
        }
        check(status.confirmed().total() == booked, "확정 인원과 확정석");
        check(status.remaining() == status.totalSeats() - booked - held, "잔여석");
        System.out.println(status.title() + " " + status.hall() + " " + status.confirmed());
        System.out.println("전체 " + status.totalSeats() + " 확보 " + held + " 잔여 " + status.remaining());
    }

    // 검사에 필요한 설정이 비어 있으면 변수 이름만 안내함
    private static String required(String name) {
        String value = System.getenv(name);
        boolean missing = value == null || value.isBlank();
        if (missing) {
            throw new IllegalStateException(name + " 환경 변수를 설정하세요.");
        }
        return value;
    }

    // 예상한 결과와 다른 첫 단계에서 검사를 중단함
    private static void check(boolean passed, String step) {
        if (!passed) {
            throw new AssertionError(step);
        }
    }
}
