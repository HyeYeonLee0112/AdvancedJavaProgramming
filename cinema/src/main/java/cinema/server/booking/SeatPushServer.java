package cinema.server.booking;

import cinema.protocol.SeatPushProtocol;
import cinema.server.db.DbConnection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;

// 예매 요청과 별도로 좌석 알림 구독을 받고 같은 회차의 고객에게만 변경을 통지함
public final class SeatPushServer {
    private static final int READ_TIMEOUT_MILLIS = 5_000;
    private static final int PING_INTERVAL_SECONDS = 10;
    private final ConcurrentMap<Socket, Watch> watches = new ConcurrentHashMap<>();

    // 고객마다 대기열을 따로 두고 아직 보내지 않은 여러 변경을 한 번의 재조회로 통합함
    private record Watch(long showtimeId, ArrayBlockingQueue<Boolean> signals) {}

    // 같은 회차에서 같은 시각에 끝나는 확보는 한 번만 예약함
    private record Expiry(long showtimeId, LocalDateTime expiresAt) {}
    private final Set<Expiry> pendingExpiries = ConcurrentHashMap.newKeySet();

    // 시작 시 알림 포트를 확보하고 포트 충돌이 발생하면 호출자에게 예외를 전달함
    public ServerSocket start(InetAddress address) throws IOException {
        ServerSocket listener = new ServerSocket(SeatPushProtocol.PORT, 16, address);
        Thread.startVirtualThread(() -> acceptLoop(listener));
        return listener;
    }

    // 예매 요청용 스레드를 점유하지 않도록 구독 연결마다 가상 스레드를 하나씩 시작함
    private void acceptLoop(ServerSocket listener) {
        try {
            while (!listener.isClosed()) {
                Socket socket = listener.accept();
                Thread.startVirtualThread(() -> serve(socket));
            }
        } catch (IOException error) {
            boolean unexpectedFailure = !listener.isClosed();
            if (unexpectedFailure) {
                System.err.println("좌석 알림 연결 수신이 중단됐습니다.");
            }
        }
    }

    // 구독 명령과 회차 번호를 검사하고 최초 좌석 조회 전에 알림을 받을 수 있도록 등록함
    private void serve(Socket socket) {
        try (socket) {
            socket.setSoTimeout(READ_TIMEOUT_MILLIS);
            var input = new DataInputStream(socket.getInputStream());
            var output = new DataOutputStream(socket.getOutputStream());
            boolean invalidCommand = !SeatPushProtocol.WATCH.equals(input.readUTF());
            if (invalidCommand) {
                return;
            }
            long showtimeId = input.readLong();
            boolean invalidShowtime = showtimeId <= 0;
            if (invalidShowtime) {
                return;
            }

            Watch watch = new Watch(showtimeId, new ArrayBlockingQueue<>(1));
            watches.put(socket, watch);
            output.writeUTF(SeatPushProtocol.READY);
            output.flush();

            sendNotifications(socket, watch, input, output);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException disconnected) {
            // 화면 이탈이나 응답 시간 초과로 연결이 끊어지면 아래에서 구독을 해제함
        } finally {
            watches.remove(socket);
        }
    }

    // 고객별 가상 스레드가 대기열을 비우며 변경 신호가 없는 동안에는 연결만 확인함
    private void sendNotifications(Socket socket, Watch watch, DataInputStream input, DataOutputStream output)
            throws IOException, InterruptedException {
        while (!socket.isClosed()) {
            boolean idle = watch.signals().poll(PING_INTERVAL_SECONDS, TimeUnit.SECONDS) == null;
            output.writeUTF(idle ? SeatPushProtocol.PING : SeatPushProtocol.CHANGED);
            output.flush();

            // 좌석 변경이 없는 동안에만 연결을 확인하고 응답이 없으면 구독을 종료함
            boolean clientStopped = idle && !input.readBoolean();
            if (clientStopped) {
                return;
            }
        }
    }

    // 예매 처리 중에는 고객의 응답을 기다리지 않고 해당 회차의 대기열에 신호만 추가함
    public void changed(long showtimeId) {
        for (Watch watch : watches.values()) {
            boolean sameShowtime = watch.showtimeId() == showtimeId;
            if (sameShowtime) {
                watch.signals().offer(true);
            }
        }
    }

    // 고객이 모두 퇴장해도 만료 전에 다른 고객이 입장할 수 있어 예약을 유지함
    void notifyAtExpiry(long showtimeId, LocalDateTime expiresAt, long remainingMicros) {
        Expiry expiry = new Expiry(showtimeId, expiresAt);
        boolean firstSchedule = pendingExpiries.add(expiry);
        if (firstSchedule) {
            Thread.startVirtualThread(() -> waitForExpiry(expiry, remainingMicros));
        }
    }

    // DB가 계산한 시간만큼 기다린 뒤 좌석 재조회를 요청함. 이미 만료됐다면 즉시 전송함
    private void waitForExpiry(Expiry expiry, long remainingMicros) {
        try {
            TimeUnit.MICROSECONDS.sleep(Math.max(0L, remainingMicros));
            changed(expiry.showtimeId());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            pendingExpiries.remove(expiry);
        }
    }

    // 재시작 이전에 만들어졌으며 아직 남아 있는 확보의 만료 신호를 복원함
    public void restoreExpiries() throws SQLException {
        // 회차와 만료 시각이 같은 좌석을 묶어서 조회함
        String sql = """
                SELECT DISTINCT screening_id, expires_at,
                       TIMESTAMPDIFF(MICROSECOND, CURRENT_TIMESTAMP(6), expires_at) AS remaining_micros
                FROM seat_claims
                WHERE claim_state = 'HELD'
                  AND expires_at > CURRENT_TIMESTAMP(6)
                """;
        try (var db = DbConnection.open();
             var statement = db.prepareStatement(sql);
             var rows = statement.executeQuery()) {
            while (rows.next()) {
                notifyAtExpiry(rows.getLong("screening_id"), rows.getObject("expires_at", LocalDateTime.class),
                        rows.getLong("remaining_micros"));
            }
        }
    }
}
