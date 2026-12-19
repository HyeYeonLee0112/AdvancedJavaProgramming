# 두 고객의 좌석 화면을 소켓 푸시로 동기화하기

> **구현 전 설계 기록** · 이 문서는 좌석 알림 기능을 구현하기 전에 작성한 단계별 예제입니다. 이후 [PR #86](https://github.com/HyeYeonLee0112/AdvancedJavaProgramming/pull/86)에서 기능을 통합했습니다. 기능이 포함된 버전에서는 아래 예제를 다시 추가할 필요가 없습니다.
>
> 실제 구현은 [통신 규칙](../cinema/src/main/java/cinema/protocol/SeatPushProtocol.java), [알림 서버](../cinema/src/main/java/cinema/server/booking/SeatPushServer.java), [클라이언트 구독](../cinema/src/main/java/cinema/client/transport/SeatSubscription.java), [예매 통합 테스트](../cinema/src/test/java/cinema/server/booking/BookingSocketCheck.java)를 참고하세요.

| 문서 정보 | 내용 |
| --- | --- |
| 버전 · 작성일 | v1.0 · 2026-12-15 KST |
| 작성자 · 변경 내용 | Codex · 회차별 좌석 변경 알림 구현 가이드 초안 |
| 기준 | 로컬 main 1ecf78d 기준으로 읽은 코드 · Eclipse, Java 21, Swing, MySQL 8 |
| 범위 | 구현 제안. 1~4단계는 서버, 5~6단계는 클라이언트, 7단계는 공동 검증 |

**목표** A가 예매를 취소하면 B는 같은 회차의 좌석 화면을 나갔다 오지 않아도 빈자리를 볼 수 있다. B가 선택한 다른 좌석과 인원은 그대로 둔다. 우선 취소 한 건으로 흐름을 확인하고 임시 확보·해제·결제 확정·시간 만료까지 확장한다.

모든 Java 경로는 `cinema/src/main/java/` 기준이다. Eclipse에서 패키지 아래 클래스를 만들고, 기존 파일에 코드를 추가한 뒤 **Ctrl + Shift + O**로 import를 정리한다. 코드 블록에 기존 클래스 선언이 없으면 해당 클래스 안에 넣는다.

## 0. 현재 코드에서 출발하기

| 먼저 열어 볼 파일 | 확인할 동작 |
| --- | --- |
| [ServerMain.java](../cinema/src/main/java/cinema/server/ServerMain.java) | 5100번에서 작업 스레드 4개가 한 연결당 한 명령을 처리한 뒤 소켓을 닫는다. |
| [BookingService.java](../cinema/src/main/java/cinema/server/booking/BookingService.java) | 취소 상태와 좌석 해제를 한 번에 확정한다. 여기서 다른 고객에게 알림이 가지 않는다. |
| [SeatMapDao.java](../cinema/src/main/java/cinema/server/movie/SeatMapDao.java) | 확정석과 만료 전 확보석을 구분한다. 만료 시각부터 빈 좌석으로 읽는다. |
| [SeatPanel.java](../cinema/src/main/java/cinema/client/booking/SeatPanel.java) | 회차에 들어오면 좌석을 조회한다. 기존 재조회 메서드는 선택을 지우거나 현재 화면을 멈추게 할 수 있다. |

**설계 선택** 같은 ServerMain 안에서 연결을 두 종류로 받는다. 기존 5100번은 예매·취소·좌석 조회에 유지한다. 새 5101번은 해당 회차의 변경 알림만 기다린다. 기존 요청 처리 스레드가 구독 대기로 모두 차는 일을 피한다. 한 PC에서 여러 창으로 시연하는 기준이며 서버 프로세스와 DB는 각각 하나다.

```mermaid
sequenceDiagram
    participant A as 고객 A
    participant S as 예매 서버 5100
    participant D as MySQL
    participant P as 같은 서버의 알림 5101
    participant B as 고객 B
    B->>P: SUBSCRIBE_SEATS + 회차 번호
    P-->>B: READY
    B->>S: GET_SEAT_MAP으로 최초 상태 확인
    S-->>B: A1 점유 중
    A->>S: CANCEL_BOOKING
    S->>D: 취소 기록 및 좌석 해제
    D-->>S: COMMIT 성공
    S->>P: changed(회차 번호)
    P-->>B: SEATS_CHANGED
    B->>S: GET_SEAT_MAP
    S-->>B: A1 선택 가능
```

알림은 다시 읽으라는 신호다. A가 취소한 직후 C가 A1을 확보했을 수도 있으므로 B는 서버가 보내 준 최신 좌석표로 그린다. 알림에는 예매번호·회원·토큰이 들어가지 않는다. 최종 중복 예매 방지는 계속 서버의 좌석 확보와 예매 확정 단계가 맡는다.

## 1. 양쪽에서 사용할 통신 규칙

### 1-1. 새 파일 `cinema/protocol/SeatPushProtocol.java`

서버와 클라이언트가 같은 명령, 포트, 읽기 순서를 사용하도록 정한다.

```java
package cinema.protocol;

// 한 연결에서 한 회차의 변경만 받도록 통신 규칙을 정의함
public final class SeatPushProtocol {
    public static final int PORT = 5101;
    public static final String WATCH = "SUBSCRIBE_SEATS";
    public static final String READY = "READY";
    public static final String CHANGED = "SEATS_CHANGED";
    public static final String PING = "PING";

    private SeatPushProtocol() {}
}
```

| 방향 | 쓰기 순서 | 의미 |
| --- | --- | --- |
| 고객 → 서버 | writeUTF(WATCH), writeLong(showtimeId), flush() | 영화 번호가 아닌 회차 번호로 등록한다. |
| 서버 → 고객 | writeUTF(READY), flush() | 등록을 마쳤다. 최초 연결과 재연결 때 모두 좌석표를 다시 읽는다. |
| 서버 → 고객 | writeUTF(CHANGED), flush() | 해당 회차의 좌석표를 다시 읽는다. |
| 서버 → 고객 → 서버 | writeUTF(PING) → writeBoolean(true), 각자 flush() | 10초간 변경이 없을 때 끊긴 연결을 확인한다. DB를 조회하지 않는다. |

각 연결의 회차는 바뀌지 않는다. 회차를 바꾸면 이전 연결을 닫고 새 회차로 연결한다. 고객이 보낸 명령이나 번호가 유효하지 않으면 서버가 연결을 닫는다. 조회 대상 유무와 판매 가능 여부는 기존 GET_SEAT_MAP 응답을 따른다.

## 2. 서버에서 요청 처리와 알림 전송 분리하기

### 2-1. 새 파일 `cinema/server/booking/SeatPushServer.java`

같은 회차를 보고 있는 연결마다 알림 대기열을 하나씩 둔다. 서비스는 대기열에 신호만 넣고 돌아간다. 실제 전송은 연결 전용 가상 스레드가 담당한다. 가상 스레드는 Java 21에서 제공하는 가벼운 작업 단위다.

```java
package cinema.server.booking;

import static cinema.protocol.SeatPushProtocol.*;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;

// 예매 요청과 별도로 회차별 구독을 받고 좌석 변경을 전달함
public final class SeatPushServer {
    private final ConcurrentMap<Socket, Watch> watches = new ConcurrentHashMap<>();

    // 고객별로 신호를 따로 보관하고 밀린 변경은 한 번의 재조회로 합침
    private record Watch(long id, ArrayBlockingQueue<Boolean> signals) {}

    // 예매 처리 스레드에서는 네트워크 응답을 기다리지 않음
    public void changed(long id) {
        for (Watch watch : watches.values()) {
            if (watch.id() == id) {
                watch.signals().offer(true);
            }
        }
    }

    // 5101번 포트를 먼저 확보해 포트 충돌을 시작할 때 확인함
    public ServerSocket start(InetAddress address) throws IOException {
        ServerSocket listener = new ServerSocket(PORT, 16, address);
        Thread.startVirtualThread(() -> acceptLoop(listener));
        return listener;
    }

    // 새 구독을 예매 요청 스레드 풀과 분리함
    private void acceptLoop(ServerSocket listener) {
        try {
            while (!listener.isClosed()) {
                Socket socket = listener.accept();
                Thread.startVirtualThread(() -> serve(socket));
            }
        } catch (IOException error) {
            if (!listener.isClosed()) {
                System.err.println("좌석 알림 연결 수신이 중단됐습니다.");
            }
        }
    }

    // 구독 등록 뒤에 READY를 보내 최초 조회 사이의 변경도 전달함
    private void serve(Socket socket) {
        try (socket) {
            socket.setSoTimeout(5000);
            var in = new DataInputStream(socket.getInputStream());
            var out = new DataOutputStream(socket.getOutputStream());
            if (!WATCH.equals(in.readUTF())) return;
            long id = in.readLong();
            if (id <= 0) return;

            Watch watch = new Watch(id, new ArrayBlockingQueue<>(1));
            watches.put(socket, watch);
            out.writeUTF(READY);
            out.flush();
            while (!socket.isClosed()) {
                boolean idle = watch.signals().poll(10, TimeUnit.SECONDS) == null;
                out.writeUTF(idle ? PING : CHANGED);
                out.flush();
                if (idle && !in.readBoolean()) return;
            }
        } catch (InterruptedException stop) {
            Thread.currentThread().interrupt();
        } catch (IOException disconnected) {
            // 화면 이탈이나 응답 시간 초과 시 아래에서 구독을 정리함
        } finally {
            watches.remove(socket);
        }
    }
}
```

대기열 크기가 1인 이유는 이미 변경 신호가 있으면 다음 조회가 여러 변경을 함께 읽기 때문이다. 하나의 대기열을 여러 고객이 공유하면 한 명만 신호를 받을 수 있으므로 연결마다 따로 만든다. 이 예시는 로컬 시연용이다. 서버 종료 시 프로세스가 끝나는 구조를 전제로 한다.

## 3. 예매 취소부터 연결하기

### 3-1. 기존 파일 `cinema/server/booking/BookingService.java`

예매 확정과 취소가 DB에 저장된 다음 해당 회차에만 신호를 보낸다. 기존 두 인자 생성자를 사용하는 검증 코드도 계속 동작하게 한다.

기존 필드는 유지하고 아래 필드를 추가한다. 기존 생성자는 아래 두 생성자로 교체한다.

```java
private final SeatPushServer push;

// 기존 검증 코드에서는 알림 포트를 열지 않고 동작함
public BookingService(AuthService authService, MockPaymentService payments) {
    this(authService, payments, new SeatPushServer());
}

// 실제 서버가 가진 구독 목록을 전달받음
public BookingService(AuthService authService, MockPaymentService payments,
                      SeatPushServer push) {
    this.authService = authService;
    this.payments = payments;
    this.push = push;
}
```

`cancelBooking()` 안의 기존 `transaction.finish(cancelled);`부터 `return result;`까지 아래 코드로 교체한다. 취소 요청에는 예매번호가 들어 있으므로 회차 번호는 성공 응답에서 꺼낸다.

```java
transaction.finish(cancelled);
// 취소와 좌석 해제가 모두 저장된 후에만 새 좌석표를 요청하게 함
if (cancelled) {
    push.changed(result.booking().summary().showtimeId());
}
return result;
```

`createBooking()`에서도 같은 위치를 교체한다.

```java
transaction.finish(confirmed);
// 확보석이 확정석으로 바뀌었음을 같은 회차에 알림
if (confirmed) {
    push.changed(request.showtimeId());
}
return result;
```

이미 성공한 요청을 다시 보낸 경우에도 재조회 신호가 한 번 더 갈 수 있다. 좌석 상태를 반전시키지 않으므로 중복 신호로 빈자리가 점유석으로 바뀌지 않는다.

### 3-2. 기존 파일 `cinema/server/ServerMain.java`

서버 시작 시 공유 객체를 하나 만들고 5100번과 5101번을 함께 연다.

`main()`의 기존 두 서비스 생성 줄을 아래처럼 바꾼다. 4단계를 나중에 진행한다면 우선 SeatHoldService의 기존 한 인자 생성자를 유지한다.

```java
// 두 서비스가 같은 구독자 목록을 사용하게 함
SeatPushServer push = new SeatPushServer();
SeatHoldService seatHoldService = new SeatHoldService(authService, push);
BookingService bookingService = new BookingService(authService, paymentService, push);
```

기존 `try (ServerSocket listener = new ServerSocket(PORT, CONNECTION_BACKLOG, loopback);` 줄 바로 밑에 다음 자원 선언을 넣는다. 그 아래의 ThreadPoolExecutor 선언과 기존 switch는 유지한다.

```java
     ServerSocket pushListener = push.start(loopback);
```

서버가 5101번을 열지 못하면 기동이 실패한다. 다른 ServerMain 실행 인스턴스가 있는지 확인한다. 5100번의 4개 작업 스레드에는 장시간 대기하는 구독을 맡기지 않는다.

## 4. 임시 확보·해제·자동 만료 연결하기

### 4-1. 기존 파일 `cinema/server/booking/SeatHoldService.java`

결제 화면으로 넘어갈 때의 좌석 확보와 결제 중단 시의 해제를 알린다. 기존 생성자 자리에 아래 필드와 생성자를 넣는다.

```java
private final SeatPushServer push;

// 기존 호출부의 한 인자 생성자를 유지함
public SeatHoldService(AuthService authService) {
    this(authService, new SeatPushServer());
}

// 예매 확정과 같은 구독자 목록을 사용함
public SeatHoldService(AuthService authService, SeatPushServer push) {
    this.authService = authService;
    this.holdSeconds = configuredHoldSeconds();
    this.push = push;
}
```

`holdSeats()`의 `transaction.finish(held);`부터 반환까지 교체한다. `notifyAtExpiry`는 4-3에서 만든다.

```java
transaction.finish(held);
// 확보가 저장된 직후와 만료 시각에 각각 좌석표를 갱신함
if (held) {
    push.changed(request.showtimeId());
    push.notifyAtExpiry(request.showtimeId(), result.expiresAt());
}
return result;
```

### 4-2. 같은 파일의 해제 결과에 회차 번호 남기기

`ReleaseSeatHoldRequest`에는 세션과 확보 번호만 있다. 기존 `releaseWithinTransaction()`에서 이미 읽은 `hold.showtimeId()`를 사용한다. 클라이언트 요청이나 공개 응답 형식을 변경할 필요가 없다.

클래스 내부에 다음 결과 타입을 추가한다.

```java
// 실제로 좌석을 해제했을 때만 알릴 회차 번호를 보관함
private record ReleaseOutcome(Optional<BookingErrorCode> error, Long changedId) {
    static ReleaseOutcome failed(BookingErrorCode code) {
        return new ReleaseOutcome(Optional.of(code), null);
    }
}
```

**내부 메서드 `releaseWithinTransaction()`에만** 다음 변경을 적용한다.

| 기존 위치 | 변경 |
| --- | --- |
| 반환 타입 `Optional<BookingErrorCode>` | `ReleaseOutcome` |
| 모든 `return Optional.of(BookingErrorCode.X);` | 오류 이름은 유지하고 `return ReleaseOutcome.failed(BookingErrorCode.X);`로 변경 |
| `alreadyReleased` 분기 | `return new ReleaseOutcome(Optional.empty(), null);` |
| `deleteHeldClaims(...)` 다음 줄 | `return new ReleaseOutcome(Optional.empty(), hold.showtimeId());` |

바깥 메서드 `releaseSeatHold()`에서 기존 `Optional<BookingErrorCode> errorCode = releaseWithinTransaction(...)`부터 반환까지 아래처럼 바꾼다. 이 메서드의 반환 타입은 그대로 둔다.

```java
ReleaseOutcome outcome = releaseWithinTransaction(connection, memberId, request.holdId());
boolean released = outcome.error().isEmpty();
transaction.finish(released);
// 이미 해제한 요청이나 실패한 요청에는 새 알림을 보내지 않음
if (released && outcome.changedId() != null) {
    push.changed(outcome.changedId());
}
return outcome.error();
```

### 4-3. `cinema/server/booking/SeatPushServer.java`에 만료 신호 추가

임시 확보는 만료 시각이 지나면 삭제 요청 없이도 빈자리로 조회된다. DB의 좌석 점유 행을 직접 지우지 않고 다시 조회하라는 신호만 예약한다. 이 예시는 서버와 MySQL이 모두 한국 시간이고 시계가 동기화된 환경을 가정한다.

```java
// 서버에 저장된 만료 시각을 기준으로 한 번만 깨어나도록 예약함
public void notifyAtExpiry(long id, java.time.LocalDateTime expiresAt) {
    Thread.startVirtualThread(() -> waitForExpiry(id, expiresAt));
}

// 같은 좌석이 이미 결제됐더라도 최신 좌석표가 실제 상태를 결정함
private void waitForExpiry(long id, java.time.LocalDateTime expiresAt) {
    var now = java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul"));
    long delay = java.time.Duration.between(now, expiresAt).toMillis();
    try {
        Thread.sleep(Math.max(0L, delay) + 250L);
        changed(id);
    } catch (InterruptedException stop) {
        Thread.currentThread().interrupt();
    }
}
```

결제하거나 일찍 해제하면 나중에 불필요한 신호가 한 번 올 수 있다. 이때도 최신 상태를 조회하므로 다른 고객의 새 예매는 유지된다. 앱에서 직접 A1을 활성화하면 이 보장이 깨진다.

### 4-4. 서버 재시작 후 예약 복원

같은 서버 파일에 아래 메서드를 추가한다. 서버가 꺼지면 메모리에서 기다리던 작업도 사라지므로 유효한 확보만 다시 읽는다. 같은 회차에서 같은 시각에 끝나는 좌석은 한 번만 예약한다.

```java
// 재시작 이전에 만들어졌으며 아직 남아 있는 확보의 만료 신호를 복원함
public void restoreExpiries() throws java.sql.SQLException {
    // 회차와 만료 시각이 같은 좌석을 묶어서 조회함
    String sql = """
            SELECT DISTINCT screening_id, expires_at
            FROM seat_claims
            WHERE claim_state = 'HELD'
              AND expires_at > CURRENT_TIMESTAMP
            """;
    try (var db = cinema.server.db.DbConnection.open();
         var statement = db.prepareStatement(sql);
         var rows = statement.executeQuery()) {
        while (rows.next()) {
            notifyAtExpiry(rows.getLong(1), rows.getObject(2, java.time.LocalDateTime.class));
        }
    }
}
```

`ServerMain.main()`에서 서버 소켓을 연 뒤 기존 accept 반복문 직전에 한 번만 호출한다.

```java
// 기존 확보 복원에 실패해도 일반 요청은 계속 받되 원인을 기록함
try {
    push.restoreExpiries();
} catch (java.sql.SQLException | IllegalStateException error) {
    System.err.println("기존 좌석 확보의 만료 알림을 복원하지 못했습니다.");
}
```

복원 실패 시 기존 확보의 자동 만료 신호가 늦거나 누락될 수 있다. DB 연결 복구 후 재시작한다. 250ms는 같은 PC에서 초 경계에 너무 일찍 조회하는 상황을 줄이기 위한 여유다.

## 5. 클라이언트에서 알림 수신하기

### 5-1. 새 파일 `cinema/client/transport/SeatSubscription.java`

한 좌석 화면에서 하나만 생성한다. 네트워크 대기와 좌석 재조회는 백그라운드에서 순서대로 하고, 결과만 Swing의 화면 처리 스레드로 넘긴다. 아래 클래스는 서버 코드를 직접 참조하지 않는다.

```java
package cinema.client.transport;

import static cinema.protocol.SeatPushProtocol.*;
import cinema.dto.movie.SeatMapResult;
import java.io.*;
import java.net.*;
import javax.swing.SwingUtilities;

// 한 회차의 변경을 수신하고 최신 좌석표를 화면에 전달함
public final class SeatSubscription implements AutoCloseable {
    public interface View {
        void receive(SeatSubscription source, SeatMapResult result);
    }

    private final long id;
    private final MovieClient movies;
    private final View view;
    private volatile boolean closed;
    private volatile Socket active;
    private Thread worker;

    public SeatSubscription(long id, MovieClient movies, View view) {
        this.id = id;
        this.movies = movies;
        this.view = view;
    }

    // 화면이 구독 객체를 저장한 뒤 한 번 호출함
    public void start() {
        worker = Thread.startVirtualThread(this::listen);
    }

    // 연결이 끊기면 1~8초 사이로 간격을 늘려 재시도함
    private void listen() {
        int seconds = 1;
        while (!closed) {
            try (Socket socket = new Socket()) {
                active = socket;
                if (closed) return;
                socket.connect(new InetSocketAddress("127.0.0.1", PORT), 2000);
                socket.setSoTimeout(25000);
                var out = new DataOutputStream(socket.getOutputStream());
                var in = new DataInputStream(socket.getInputStream());
                out.writeUTF(WATCH);
                out.writeLong(id);
                out.flush();
                if (!READY.equals(in.readUTF())) throw new IOException("구독 거절");
                refresh();
                seconds = 1;
                while (!closed) {
                    String message = in.readUTF();
                    if (PING.equals(message)) {
                        out.writeBoolean(true);
                        out.flush();
                    } else if (CHANGED.equals(message)) {
                        refresh();
                    } else {
                        throw new IOException("알 수 없는 좌석 알림");
                    }
                }
            } catch (IOException disconnected) {
                if (closed) return;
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
        SeatMapResult result = movies.getSeatMap(id);
        if (closed) return;
        if (!result.success()) {
            switch (result.errorCode()) {
                case NETWORK_ERROR, REQUEST_TIMEOUT, SERVER_ERROR ->
                    throw new IOException("좌석 재조회 실패");
                default -> { /* 화면에서 마감 또는 유효하지 않은 회차를 처리함 */ }
            }
        }
        SwingUtilities.invokeLater(() -> view.receive(this, result));
    }

    // 대기 중인 읽기와 재연결을 중단하며 화면에서 종료를 기다리지 않음
    @Override
    public void close() {
        closed = true;
        if (worker != null) worker.interrupt();
        Socket socket = active;
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException error) {
                System.err.println("좌석 알림 소켓 종료 실패");
            }
        }
    }
}
```

이 클래스에서 한 번에 하나의 조회만 수행한다. 예매 요청은 기존 SocketMovieClient가 별도 연결로 보낸다. 연결이 끊어지면 기존 좌석표를 유지하고 재연결 직후 빠진 변경을 다시 읽는다. 최초 구현에서는 연결 장애를 콘솔에 출력한다. 발표 화면에서 상태를 보여 주려면 별도 안내 라벨을 추가한다.

## 6. Swing에서 현재 선택을 보존하며 좌석표 바꾸기

### 6-1. 기존 파일 `cinema/client/booking/SeatPanel.java`

화면에 보일 때만 현재 회차를 구독한다. 같은 회차를 다시 열어도 이전 구독에서 늦게 도착한 응답을 버린다.

`import cinema.client.transport.SeatSubscription;`을 추가하고 클래스 선언을 바꾼다.

```java
public class SeatPanel extends JPanel implements SeatSubscription.View {
```

아래 필드와 메서드를 클래스 안에 추가한다. `HierarchyEvent`는 `java.awt.event.HierarchyEvent`를 사용한다.

```java
private SeatSubscription subscription;

// 화면 표시 상태가 바뀔 때만 구독을 교체함
private void handleVisibility(java.awt.event.HierarchyEvent event) {
    long mask = java.awt.event.HierarchyEvent.SHOWING_CHANGED;
    boolean changed = (event.getChangeFlags() & mask) != 0;
    if (changed) restartSubscription();
}

// 화면을 떠나거나 영화가 바뀌면 이전 연결을 닫음
private void stopSubscription() {
    SeatSubscription previous = subscription;
    subscription = null;
    if (previous != null) previous.close();
}

// 현재 좌석 화면이 실제로 보일 때만 연결함
private void restartSubscription() {
    stopSubscription();
    if (!isShowing() || currentShowtime == null) return;
    subscription = new SeatSubscription(currentShowtime.showtimeId(), movieClient, this);
    subscription.start();
}

// 화면을 나갔다가 같은 회차에 돌아온 경우도 구독 객체로 구분함
@Override
public void receive(SeatSubscription source, SeatMapResult result) {
    if (source != subscription || !isShowing()) return;
    if (!result.success()) {
        stopSubscription();
        JOptionPane.showMessageDialog(this, toSeatMapErrorMessage(result.errorCode()));
        if (onBackToShowtimes != null) onBackToShowtimes.run();
        return;
    }
    applySeatMap(result);
}
```

다음 세 군데에 한 줄씩 넣는다.

| 삽입 위치 | 추가할 코드 |
| --- | --- |
| 생성자에서 createPanel()과 updateAllStates() 다음 | `addHierarchyListener(this::handleVisibility);` |
| loadShowtime() 시작, currentShowtime을 바꾸기 전 | `stopSubscription();` |
| loadShowtime() 성공 경로의 마지막 updateAllStates() 다음 | `restartSubscription();` |

현재 ClientMain은 loadShowtime()을 먼저 호출하고 showPage("SEAT")로 화면을 연다. 처음에는 isShowing()이 false이므로 실제 표시 이벤트에서 연결된다. 내용 확인에서 뒤로 돌아오는 경로도 같은 이벤트가 처리한다.

### 6-2. 같은 파일에서 좌석 조회와 그리기 분리하기

기존 `loadSeatMap(long showtimeId)` 앞부분에서 서버를 호출하고 실패를 안내하는 부분은 유지한다. 그 아래 `occupiedSeats.clear();`부터 마지막 `return true;`까지 아래 두 줄로 바꾼다.

```java
applySeatMap(result);
return true;
```

다음 메서드를 별도로 추가한다. 선택 목록은 네트워크 요청을 보낼 때가 아니라 응답을 적용하는 순간에 읽는다. 사용자가 응답을 기다리는 동안 새로 고른 자리를 보존하기 위해서다.

```java
// 최신 좌석표에서 여전히 선택 가능한 좌석만 남기고 인원 수는 유지함
private void applySeatMap(SeatMapResult result) {
    occupiedSeats.clear();
    seatIdByCode.clear();
    seatCodeById.clear();
    for (SeatInfo seat : result.seats()) {
        seatIdByCode.put(seat.seatName(), seat.seatId());
        seatCodeById.put(seat.seatId(), seat.seatName());
        if (!seat.available()) occupiedSeats.add(seat.seatName());
    }

    // 점유되었거나 배치에서 사라진 좌석만 선택 목록에서 제외함
    List<String> removed = new ArrayList<>();
    for (String code : selectedSeats) {
        boolean missing = !seatIdByCode.containsKey(code);
        if (missing || occupiedSeats.contains(code)) removed.add(code);
    }
    selectedSeats.removeAll(removed);
    for (Map.Entry<String, JToggleButton> entry : seatButtonMap.entrySet()) {
        String code = entry.getKey();
        JToggleButton button = entry.getValue();
        boolean busy = occupiedSeats.contains(code) || !seatIdByCode.containsKey(code);
        boolean selected = selectedSeats.contains(code);
        button.setEnabled(!busy);
        button.setSelected(selected);
        styleSeatButton(button, busy, selected);
    }
    updateAllStates();
    if (!removed.isEmpty()) {
        seatLimitWarningLabel.setText(String.join(", ", removed)
                + " 좌석을 선택할 수 없어 해제했습니다.");
    }
}
```

**주의할 기존 코드**

- `reloadCurrentShowtimeSeats()`는 선택을 모두 지운다. 변경 알림에서 이 메서드를 호출하지 않는다.
- `reloadCurrentShowtimeSeatsAndDeselect(...)`는 결제 충돌 복귀 전용으로 둔다. 현재는 보존할 좌석을 임시 목록에 복사한 뒤 selectedSeats를 비우므로 중복 추가되지 않는다.
- 기존 `loadShowtime()`의 최초 동기 조회는 그대로 남는다. 이 가이드가 백그라운드로 분리하는 대상은 구독 이후의 자동 조회다. 첫 진입에는 기존 조회와 READY 뒤 동기화가 각각 한 번 발생한다.

### 6-3. 기존 파일 `cinema/client/ClientMain.java`

결제 완료를 로컬에 따로 기록하던 경로를 정리한다. 서버가 반환한 최신 좌석 상태에 예전 점유 정보를 덧씌우면 다른 창에서 취소한 좌석이 다시 막힐 수 있다.

1. `paymentResult -> {` 내부에서 `seatPanelHolder[0].markSeatsBooked(...)` 호출을 감싼 조건문만 제거한다. `activeHoldId[0] = null;`, 완료 데이터 전달, 완료 화면 이동은 유지한다.
2. SeatPanel에서 `bookedSeatsByShowtime` 필드와 `markSeatsBooked()`, `releaseBookedSeats()`를 제거한다. 6-2를 완료하면 조회 결과에 로컬 기록을 합치는 코드도 사라진다.
3. Eclipse의 **Ctrl + H → File Search**로 위 세 이름을 검색한다. 다른 브랜치에 호출부가 추가됐다면 사용처를 먼저 확인한다. 확인 화면·결제 화면의 충돌 처리와 기존 예매 취소 요청은 유지한다.

## 7. 두 창으로 직접 검증하기

서버 한 개와 ClientMain 두 개를 실행한다. 서로 다른 고객으로 로그인한다. 시작 전이고 빈 좌석이 있는 **동일한 날짜·시간·상영관·회차 번호**를 사용한다. 시연 데이터가 있으면 내일 2관 라라랜드 23시가 편하다. 데이터 초기화는 필요 없다.

### 7-1. 가장 먼저 확인할 취소 재현

1. A가 A1을 예매하고 예매 내역을 연다.
2. B가 같은 회차에 들어가 A1이 비활성인지 확인한다. B는 일반 1명과 A2를 선택한다.
3. B 화면은 그대로 두고 A가 A1 예매를 취소한다.
4. B가 화면을 다시 열거나 새로고침하지 않아도 A1이 활성화되어야 한다. 일반 1명, A2 선택과 요약 금액은 유지되어야 한다.
5. B가 A2를 해제하고 A1을 선택해 결제 진입까지 확인한다. 좌석 활성화와 실제 확보가 모두 성공해야 한다.

### 7-2. 놓치기 쉬운 경계 조건

| 상황 | 재현 | 기대 결과 |
| --- | --- | --- |
| 선택과 확보 구분 | B가 2명과 A1·A2를 선택한다. A도 A1을 클릭한 후 결제 화면에 진입한다. | 단순 클릭 시 변화 없음. A의 확보 성공 후 B는 A1만 해제되고 A2와 2명이 유지된다. |
| 결제 중단 | A가 결제 화면에서 뒤로 간다. | 해제 성공 후 B의 A1이 활성화된다. 자동으로 다시 선택되지는 않는다. |
| 시간 만료 | 서버 실행 설정의 CINEMA_SEAT_HOLD_SECONDS를 15로 지정해 재시작한다. A가 확보 후 앱을 강제 종료한다. | 해제 요청 없이도 만료 후 B가 A1을 다시 선택할 수 있다. 검증 후 기존 설정을 복구한다. |
| 확정 후 만료 신호 | A가 만료 전에 결제하고 원래 만료 시각까지 기다린다. | B의 A1은 계속 막힌다. |
| 회차 분리 | A가 1관 A1을 변경하고 B는 2관의 같은 영화·시각을 본다. | B가 보고 있는 2관 좌석표에 1관 상태가 섞이지 않는다. |
| 빠른 화면 이동 | B가 같은 회차에 들어갔다가 나와 다른 회차로 이동한다. | 이전 구독의 늦은 응답이 새 화면을 바꾸지 않는다. |
| 연결 복구 | B가 좌석 화면을 연 상태에서 서버를 재시작한다. | 재연결 후 READY로 다시 조회한다. 로그인 세션 복원은 별도 기능이다. |
| 취소 실패 | 격리된 테스트 DB에서 [BookingSocketCheck](../cinema/src/test/java/cinema/server/booking/BookingSocketCheck.java)의 좌석 해제 실패를 재현하고 취소의 push.changed()에 중단점을 둔다. | DB 변경이 실패하면 취소 알림이 나가지 않는다. |
| 요청 처리 분리 | 좌석 화면을 5개 열어 놓고 다른 창에서 영화 목록을 조회한다. | 기존 작업 스레드 4개가 구독을 기다리느라 멈추지 않는다. |

### 7-3. 문제가 생기면 어디를 볼까?

| 증상 | 확인 순서 |
| --- | --- |
| 취소해도 아무 변화가 없음 | 5101 연결 → READY 수신 → 두 서비스에 전달한 push가 같은 객체인지 → 취소 성공 뒤 changed()에 넘어간 회차 번호 |
| 한 명만 갱신됨 | 한 회차의 고객들이 대기열 하나를 공유하는지 확인한다. 대기열은 연결별로 하나다. |
| 좌석이 풀렸다가 다시 막힘 | 최신 좌석표의 available 값과 로컬 bookedSeatsByShowtime 합산 코드 잔존 여부를 확인한다. |
| 알림마다 선택이 사라짐 | loadShowtime() 또는 reloadCurrentShowtimeSeats()를 알림 수신부에서 다시 호출하는지 확인한다. |
| 최초 예매는 되는데 만료만 늦음 | DB와 서버의 한국 시간 설정, 만료 예약 호출, 재시작 시 restoreExpiries() 실패 로그를 확인한다. |

## 8. 작업을 나누는 기준

- **서버 담당** 1~4단계를 맡는다. 공통 규격을 먼저 공유하고 기존 예매·취소 통합 검증을 다시 실행한다. DB 스키마와 기존 5100번 요청 형식은 변경하지 않는다.
- **화면 담당** 5~6단계를 맡는다. 기존 화면 이탈·복귀와 결제 충돌 처리에 영향이 없는지 확인한다.
- **공동 완료 조건** 7-1의 화면 녹화와 7-2 결과를 남긴다. 동시 좌석 확보 경쟁은 기존 서버 검증으로 막고, 알림은 그 결과를 다른 고객에게 보여 주는 역할만 맡는다.

이 가이드의 범위는 고객 좌석 화면이다. 관리자 편성 변경, 영화 종영, 회차 목록의 잔여석, 관리자 통계 화면의 자동 갱신은 포함하지 않는다. DB에 직접 SQL을 실행한 변경도 자동 발행되지 않는다.
