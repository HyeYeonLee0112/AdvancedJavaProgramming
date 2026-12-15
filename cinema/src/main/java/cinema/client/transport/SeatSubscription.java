package cinema.client.transport;

import static cinema.protocol.SeatPushProtocol.*;
import cinema.dto.movie.SeatMapResult;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import javax.swing.SwingUtilities;

// 한 회차의 변경을 수신하고 최신 좌석표를 화면에 전달함
public final class SeatSubscription implements AutoCloseable {
    public interface View {
        // 화면이 이전 구독에서 늦게 도착한 결과를 구분할 수 있도록 발신 구독을 함께 전달함
        void receive(SeatSubscription source, SeatMapResult result);
    }

    private final long showtimeId;
    private final MovieClient movies;
    private final View view;
    private volatile boolean closed;
    private volatile Socket active;
    private Thread worker;

    // 화면에서 선택한 회차와 기존 좌석 조회 API를 연결함
    public SeatSubscription(long showtimeId, MovieClient movies, View view) {
        this.showtimeId = showtimeId;
        this.movies = movies;
        this.view = view;
    }

    // 화면이 구독 객체를 저장한 뒤 한 번 호출함
    public void start() {
        boolean alreadyStarted = worker != null || closed;
        if (alreadyStarted) {
            return;
        }
        worker = Thread.startVirtualThread(this::listen);
    }

    // 연결이 끊기면 1~8초 사이로 간격을 늘려 재시도함
    private void listen() {
        int seconds = 1;
        while (!closed) {
            try (Socket socket = new Socket()) {
                active = socket;
                boolean closedBeforeConnect = closed;
                if (closedBeforeConnect) {
                    return;
                }
                socket.connect(new InetSocketAddress("127.0.0.1", PORT), 2000);
                socket.setSoTimeout(25000);
                // 한 연결의 회차는 변경하지 않고 화면에서 다른 회차를 열면 새로 연결함
                var out = new DataOutputStream(socket.getOutputStream());
                var in = new DataInputStream(socket.getInputStream());
                out.writeUTF(WATCH);
                out.writeLong(showtimeId);
                out.flush();
                boolean rejected = !READY.equals(in.readUTF());
                if (rejected) {
                    throw new IOException("좌석 구독이 거절됐습니다.");
                }
                refresh();
                seconds = 1;
                while (!closed) {
                    String message = in.readUTF();
                    // 연결 확인에는 DB 조회 없이 응답하고 실제 변경 신호를 받았을 때만 다시 조회함
                    boolean isPing = PING.equals(message);
                    if (isPing) {
                        out.writeBoolean(true);
                        out.flush();
                    } else {
                        boolean seatsChanged = CHANGED.equals(message);
                        if (seatsChanged) {
                            refresh();
                        } else {
                            throw new IOException("알 수 없는 좌석 알림");
                        }
                    }
                }
            } catch (IOException disconnected) {
                boolean closedDuringRead = closed;
                if (closedDuringRead) {
                    return;
                }
                System.err.println("좌석 알림 재연결을 기다립니다.");
            } finally {
                active = null;
            }
            try {
                Thread.sleep(seconds * 1000L);
                seconds = Math.min(8, seconds * 2);
            } catch (InterruptedException stop) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    // 등록 직후에도 다시 읽어 최초 화면 조회와 구독 사이의 변경을 반영함
    private void refresh() throws IOException {
        SeatMapResult result = movies.getSeatMap(showtimeId);
        boolean closedDuringRefresh = closed;
        if (closedDuringRefresh) {
            return;
        }
        boolean refreshFailed = !result.success();
        if (refreshFailed) {
            switch (result.errorCode()) {
                case NETWORK_ERROR, REQUEST_TIMEOUT, SERVER_ERROR ->
                    throw new IOException("좌석 재조회 실패");
                default -> { /* 화면에서 마감 또는 유효하지 않은 회차를 처리함 */ }
            }
        }
        // 소켓과 DB 응답을 기다리는 동안 화면이 멈추지 않도록 결과만 화면 스레드에 전달함
        SwingUtilities.invokeLater(() -> deliver(result));
    }

    // 화면 처리를 기다리던 사이에 구독이 종료됐으면 이전 결과를 폐기함
    private void deliver(SeatMapResult result) {
        boolean stillSubscribed = !closed;
        if (stillSubscribed) {
            view.receive(this, result);
        }
    }

    // 대기 중인 읽기와 재연결을 중단하며 화면에서 종료를 기다리지 않음
    @Override
    public void close() {
        closed = true;
        boolean workerStarted = worker != null;
        if (workerStarted) {
            worker.interrupt();
        }
        Socket socket = active;
        boolean hasActiveSocket = socket != null;
        if (hasActiveSocket) {
            try {
                socket.close();
            } catch (IOException error) {
                System.err.println("좌석 알림 소켓 종료 실패");
            }
        }
    }
}
