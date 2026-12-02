# Java 소켓 통신을 `ServerMain` 코드로 읽기

**서버는 연결을 받고, 그 연결에서 로그인 데이터를 읽고, 처리 결과를 같은 연결로 보냅니다.** 이 문서는 그 동작을 `accept()`부터 `close()`까지 따라갑니다. 현재 Swing 앱은 `MockAuthClient`로 화면을 시험하고 있어요. 아래 클라이언트 전송 예시는 `ServerMain`이 어떤 데이터를 기다리는지 이해하기 위한 것입니다. [현재 ClientMain](../../../cinema/src/main/java/cinema/client/ClientMain.java#L28) · [현재 ServerMain](../../../cinema/src/main/java/cinema/server/ServerMain.java)

## 1. 서버 소켓과 연결 소켓부터 구분하기

프로그램끼리 TCP로 통신하려면 서버가 **어느 주소의 어느 포트에서 연결을 받을지** 정합니다. 현재 서버가 듣는 주소는 `127.0.0.1:5100`입니다. `127.0.0.1`은 지금 코드를 실행하는 PC 자신이고, `5100`은 그 PC에서 이 서버를 찾는 포트 번호입니다.

| 코드에 나오는 이름 | Java 표준 API | 하는 일 |
| --- | --- | --- |
| `loopback` | `java.net.InetAddress` | 연결을 받을 IP 주소를 나타냅니다. |
| `listener` | `java.net.ServerSocket` | 새 연결을 기다리고 `accept()`로 하나씩 받습니다. |
| `clientSocket` | `java.net.Socket` | `accept()`가 돌려준 연결 하나입니다. 이 소켓에서 데이터를 읽고 씁니다. |

`ServerSocket.accept()`는 지금 받아 갈 연결이 있으면 그 연결을 위한 `Socket`을 돌려줍니다. 받아 갈 연결이 없으면 그 자리에서 기다려요. 서버는 `listener` 하나로 연결을 계속 받고, 받을 때마다 새로운 `clientSocket`을 얻습니다. [Java 21 ServerSocket](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/net/ServerSocket.html#accept())

## 2. `accept()`와 `execute()` 사이에서 무슨 일이 생기나요?

```java
Socket clientSocket = listener.accept();
workers.execute(() -> handle(clientSocket, authHandler, movieHandler));
```

첫 번째 줄은 **운영체제가 받아 둔 연결 하나를 가져오는 줄**입니다. 두 번째 줄은 **그 연결에서 `handle()`을 실행할 작업을 스레드 풀에 맡기는 줄**입니다. `() -> handle(...)`는 스레드 풀이 차례가 되었을 때 실행할 작업이에요.

### 5번 연결이 어디 있는지 한 줄씩 따라가기

1번부터 4번까지 처리 중이고, 작업 대기열은 비어 있다고 가정해요. 여기에 5번 연결이 들어온 순간부터 보면 두 대기열이 왜 따로 있는지 보입니다.

| 시점 | 운영체제 연결 대기열 | Java 작업 대기열 | 처리 중인 작업 |
| --- | --- | --- | --- |
| 5번 연결이 들어온 직후 | **5번 연결** | 비어 있음 | 1번, 2번, 3번, 4번 |
| `listener.accept()` 반환 직후 | 비어 있음 | 비어 있음 | 1번, 2번, 3번, 4번 |
| `workers.execute(...)` 호출 직후 | 비어 있음 | **5번 작업** | 1번, 2번, 3번, 4번 |
| 2번을 처리하던 스레드가 빔 | 비어 있음 | 비어 있음 | 1번, **5번**, 3번, 4번 |

두 번째 줄에서 **5번이 두 대기열에 모두 없어 보이는 이유**는, `accept()`가 돌려준 `Socket`을 지금 `main()`의 `clientSocket` 변수가 들고 있기 때문이에요. 그다음 줄의 `execute()`가 **이 소켓으로 `handle()`을 실행할 작업**을 작업 대기열에 넣습니다.

| 코드 | 어느 시점에 기다리나요? | 누가 관리하나요? |
| --- | --- | --- |
| `CONNECTION_BACKLOG = 16` | `accept()` 전. 연결을 받아 가기를 기다립니다. | 운영체제 쪽 연결 대기열. `16`은 Java가 요청한 크기입니다. |
| `WORK_QUEUE_CAPACITY = 16` | `accept()` 후. 작업 스레드가 비기를 기다립니다. | `ThreadPoolExecutor`에 전달한 `ArrayBlockingQueue`. |
| `WORKER_COUNT = 4` | 차례가 와서 `handle()`을 실행합니다. | 스레드 풀에 속한 작업 스레드 4개. |

구현에서 첫 번째 `WORKER_COUNT`는 기본 스레드 수, 두 번째는 최대 스레드 수입니다. 둘 다 4라서 작업 스레드는 필요에 따라 4개까지 만들어지고, 작업을 마치면 대기열에서 다음 작업을 가져옵니다. 네 스레드가 바쁘고 작업 대기열 16칸도 꽉 찼다면, `execute()`에서 예외가 발생해 그때 받아 둔 `clientSocket`을 닫습니다. [Java 21 ThreadPoolExecutor](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/concurrent/ThreadPoolExecutor.html) · [연결을 받는 main 코드](../../../cinema/src/main/java/cinema/server/ServerMain.java#L35)

예를 들어 `accept()`로 연결을 계속 받는 동안 처리 중인 작업이 하나도 끝나지 않았다고 가정해 보세요. **1~4번은 처리 중**, **5~20번은 작업 대기열**, **21번은 제출이 거절되어 연결 종료**입니다. 이 숫자는 이미 `accept()`로 받은 작업을 기준으로 합니다.

### `while (!Thread.currentThread().isInterrupted())`는 왜 있나요?

`main` 스레드는 작업을 넘기고 나면 다시 연결을 받아야 합니다. 반복의 맨 앞에서 **현재 스레드에 중단 요청이 들어왔는지** 확인합니다. 요청 표시가 있으면 반복을 끝내고, 표시가 없으면 `accept()`를 호출해 다음 연결을 받습니다. `accept()`가 연결을 기다리는 동안에는 반복 조건을 다시 검사할 때까지 이 줄에 돌아오지 않습니다. [Java 21 Thread.isInterrupted](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/lang/Thread.html#isInterrupted())

## 3. 로그인 명령은 실제로 어떻게 전송되나요?

`Socket`은 **바이트를 주고받는 연결**을 제공합니다. 서버는 이 연결에 `DataInputStream`과 `DataOutputStream`을 붙여 문자열, 숫자, 참·거짓 값을 Java 메서드로 읽고 씁니다.

| 송신 쪽에서 쓰는 메서드 | 수신 쪽에서 읽는 메서드 | 주고받는 값 |
| --- | --- | --- |
| `writeUTF()` | `readUTF()` | 명령, 이메일, 비밀번호, 이름, 토큰, 오류 코드 |
| `writeBoolean()` | `readBoolean()` | 성공 여부 `true` 또는 `false` |
| `writeLong()` | `readLong()` | 회원 번호 |

### `writeUTF("LOGIN")`이 쓰는 바이트

`writeUTF("LOGIN")`을 한 번 호출했을 때 나오는 **7바이트**를 왼쪽부터 읽어 보세요.

| 읽는 단계 | ① 앞의 2바이트 | ② 그 길이만큼 이어지는 본문 |
| --- | --- | --- |
| 실제로 전송되는 값 | **`00 05`** | **`4C 4F 47 49 4E`** |
| `readUTF()`가 해석한 값 | 뒤에 오는 본문은 **5바이트** | `L` · `O` · `G` · `I` · `N` |

`readUTF()`가 이 7바이트를 읽으면 명령 문자열 `"LOGIN"` 하나를 돌려줘요. 클라이언트가 이어서 `writeUTF(email)`을 호출했다면, 바로 다음 바이트부터 이메일의 **길이 → 본문**이 시작합니다. 그래서 서버 쪽에서 `readUTF()`를 한 번 더 호출하면 이메일 하나를 읽을 수 있어요. 길이는 글자 수 대신 변환된 **바이트 수**를 뜻합니다. Java의 두 메서드는 수정 UTF-8로 짝을 맞춰 읽고 씁니다. [Java 21 DataOutputStream.writeUTF](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/io/DataOutputStream.html#writeUTF(java.lang.String)) · [Java 21 DataInputStream.readUTF](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/io/DataInputStream.html#readUTF())

## 4. 로그인 요청 하나를 코드에서 따라가기

클라이언트가 `LOGIN → 이메일 → 비밀번호` 순으로 쓰면, `ServerMain.handle()`이 먼저 `LOGIN`을 읽고 `AuthRequestHandler.login()`에 처리를 맡깁니다. 핸들러 안의 첫 `readUTF()`는 이메일을 읽고, 그다음 `readUTF()`는 비밀번호를 읽습니다. [요청 분기](../../../cinema/src/main/java/cinema/server/ServerMain.java#L73) · [로그인 요청 읽기](../../../cinema/src/main/java/cinema/server/auth/AuthRequestHandler.java#L33)

```mermaid
sequenceDiagram
    participant C as 예제 클라이언트
    participant L as ServerMain.main() 연결 받기
    participant H as ServerMain.handle() 작업 스레드
    participant R as AuthRequestHandler.login() 요청 처리
    participant A as AuthService.login() 인증 처리
    C->>L: 127.0.0.1:5100에 연결
    L->>H: accept로 받은 소켓의 작업을 execute로 제출
    C->>H: 스트림에 LOGIN, 이메일, 비밀번호를 순서대로 씀
    H->>R: LOGIN 명령을 읽고 로그인 처리 호출
    R->>A: 이메일·비밀번호를 읽어 LoginRequest로 전달
    A-->>R: 성공 정보 또는 오류 코드를 담은 LoginResult
    R->>R: 성공 여부를 먼저 쓰고 해당 결과를 씀
    R-->>H: 응답 작성 완료
    H-->>C: 응답을 전송함
    H->>H: 해당 연결의 Socket 닫기
```

이 그림의 클라이언트는 **아래 실습 예제**예요. 연결이 이루어진 뒤 클라이언트가 먼저 보낸 바이트도 작업 스레드가 나중에 읽을 수 있습니다. `AuthService.login()`이 회원과 비밀번호를 확인하고 성공하면 세션 토큰을 발급합니다. `AuthRequestHandler.login()`은 반환된 결과를 아래 순서로 써요. [현재 AuthService.login](../../../cinema/src/main/java/cinema/server/auth/AuthService.java#L67)

| 요청 | 서버가 읽는 순서 | 성공 응답 | 실패 응답 |
| --- | --- | --- | --- |
| 로그인 | `UTF("LOGIN") → UTF(이메일) → UTF(비밀번호)` | `boolean(true) → long(회원 번호) → UTF(표시 이름) → UTF(세션 토큰)` | `boolean(false) → UTF(오류 코드)` |
| 회원가입 | `UTF("SIGN_UP") → UTF(이메일) → UTF(비밀번호) → UTF(표시 이름)` | `boolean(true) → long(새 회원 번호)` | `boolean(false) → UTF(오류 코드)` |

응답을 읽는 쪽은 첫 번째 `readBoolean()` 결과를 보고 다음에 읽을 메서드를 결정합니다. 로그인에 실패했다면 다음에 오는 값은 `readUTF()`로 읽을 오류 코드예요. 정의되지 않은 명령을 받은 경우 서버는 `false → INVALID_INPUT`을 보냅니다. [인증 응답의 값과 의미](../../api/auth.md)

### 읽기 제한 시간과 연결 종료

- `clientSocket.setSoTimeout(5000)`은 **소켓에서 데이터가 올 때까지 기다리는 읽기 동작**에 적용됩니다. 실행 순서를 보면 작업 스레드가 `handle()`을 시작하고 나서 설정합니다. [Java 21 Socket.setSoTimeout](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/net/Socket.html#setSoTimeout(int))
- 서버는 응답을 다 쓰면 `output.flush()`를 호출합니다. `try (clientSocket)`을 빠져나갈 때 **지금 처리한 클라이언트 소켓**이 닫힙니다. 다음 연결은 `main()`에서 계속 받습니다.
- 연결이 응답 전에 끊기면 읽는 쪽에서 데이터가 끝났다는 예외가 날 수 있습니다. `false` 응답을 받는 경우는 서버가 실제로 성공 여부와 오류 코드를 보낸 경우입니다.

## 5. Eclipse에서 실행하고 직접 값을 보내 보기

Eclipse에서 **`cinema` 프로젝트 → `src/main/java` → `cinema.server` → `ServerMain.java`**를 열고 **Run As → Java Application**으로 실행합니다. 서버 콘솔에 `인증 서버 실행 중 · 127.0.0.1:5100`이 표시되면 접속을 받을 준비가 된 것입니다. 로컬에서 JDK 21의 `jshell`을 별도로 열어 아래 예제를 붙여 넣습니다.

<details>
<summary>잘못된 이메일로 로그인 요청을 보내는 실습</summary>

```java
import java.net.Socket;
import java.io.DataInputStream;
import java.io.DataOutputStream;

try (Socket socket = new Socket("127.0.0.1", 5100)) {
    socket.setSoTimeout(3000);
    DataOutputStream toServer = new DataOutputStream(socket.getOutputStream());
    DataInputStream fromServer = new DataInputStream(socket.getInputStream());

    toServer.writeUTF("LOGIN");
    toServer.writeUTF("bad-email");
    toServer.writeUTF("example-only");
    toServer.flush();

    boolean success = fromServer.readBoolean();
    System.out.println(success);
    if (!success) {
        System.out.println(fromServer.readUTF());
    }
}
```

예상 결과는 `false`와 `INVALID_INPUT`입니다. 형식에 맞지 않는 이메일을 보내므로 `AuthService.login()`이 DB 조회 전에 실패를 반환하는 경로를 볼 수 있습니다.

</details>

| 처음 확인할 것 | 의미 |
| --- | --- |
| 앱이 `127.0.0.1:5100`에 연결을 못 함 | `ServerMain` 콘솔에 실행 문구가 있는지 확인합니다. |
| 앱이 연결됐는데 응답을 기다림 | 명령과 필드 개수를 맞췄는지, 쓰는 쪽에서 `flush()`를 호출했는지 확인합니다. |
| `false → INVALID_INPUT`이 찍힘 | 소켓 연결과 요청·응답 흐름이 동작했고, 입력 검증에서 요청이 거절됐습니다. |

## 다시 읽어 볼 질문

- **`accept()`가 돌려주는 값은?** 이번 클라이언트와 통신할 `Socket`입니다.
- **네 스레드가 바쁠 때 `execute()`를 부르면?** 자리가 있다면 작업이 대기열에서 기다립니다.
- **`readUTF()`가 문자열 하나의 끝을 어떻게 알까요?** 앞에 적힌 바이트 수를 먼저 읽습니다.
- **로그인 결과의 첫 값을 읽고 나서 무엇을 하나요?** `true`라면 회원 번호부터 읽고, `false`라면 오류 코드 문자열을 읽습니다.

*코드 추적은 로컬 `ServerMain.java` 기준입니다. 해당 파일은 확인 당시 Git에 추가되기 전이어서 작성 이력은 확인되지 않았습니다.*
