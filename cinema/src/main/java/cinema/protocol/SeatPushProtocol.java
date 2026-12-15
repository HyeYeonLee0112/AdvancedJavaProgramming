package cinema.protocol;

// 서버와 클라이언트가 한 연결에서 한 회차의 좌석 변경 알림을 주고받는 규칙을 정의함
public final class SeatPushProtocol {
    // 기존 예매 요청 포트와 구분해 좌석 알림 연결에만 사용함
    public static final int PORT = 5101;

    // 고객이 이 명령 뒤에 회차 번호를 long으로 보내 구독을 요청함
    public static final String WATCH = "SUBSCRIBE_SEATS";
    // 최초 연결과 재연결에서 구독이 완료되면 고객이 최신 좌석표를 조회하도록 알림을 전송함
    public static final String READY = "READY";
    // 해당 회차의 좌석 상태가 바뀌면 고객이 좌석표를 다시 조회하도록 알림을 전송함
    public static final String CHANGED = "SEATS_CHANGED";
    // 10초간 변경이 없으면 서버가 연결을 확인하고 고객은 boolean 값 true로 응답함
    public static final String PING = "PING";

    // 공통 상수만 사용하도록 객체 생성을 제한함
    private SeatPushProtocol() {}
}
