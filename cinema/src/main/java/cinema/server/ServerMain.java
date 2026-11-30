package cinema.server;

import cinema.dto.auth.AuthErrorCode;
import cinema.dto.auth.LoginRequest;
import cinema.dto.auth.SignUpRequest;

import cinema.server.auth.AuthService;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

// 클라이언트 연결을 받아 인증 요청과 응답을 전달한다.
public final class ServerMain {
    private static final String LOCAL_ADDRESS = "127.0.0.1";
    private static final int PORT = 5100;
    // 작업 스레드 개수
    private static final int WORKER_COUNT = 4;
    
    //새 연결 → [CONNECTION_BACKLOG: accept() 대기] → accept() → [WORK_QUEUE_CAPACITY:스레드 대기] → handle()
    // 운영체제에 요청하는 연결 대기열 크기다. accept()가 연결을 가져가기 전까지 대기한다.
    private static final int CONNECTION_BACKLOG = 16;
    // accept()로 이미 받은 연결 중 작업 스레드를 기다리는 작업을 최대 16개 보관한다.
    private static final int WORK_QUEUE_CAPACITY = 16;

    private static final int READ_TIMEOUT_MILLIS = 5000;

    // 들어오는 연결을 하나씩 받고, 연결 처리를 작업 스레드에 맡긴다.
    public static void main(String[] args) throws IOException {
        InetAddress loopback = InetAddress.getByName(LOCAL_ADDRESS);

        // 서버가 실행되는 동안 모든 작업 스레드가 같은 인증 서비스와 세션 저장소를 사용한다.
        AuthService authService = new AuthService();

        try (ServerSocket listener = new ServerSocket(PORT, CONNECTION_BACKLOG, loopback);
             ThreadPoolExecutor workers = new ThreadPoolExecutor(
                     WORKER_COUNT, WORKER_COUNT, 0, TimeUnit.SECONDS,
                     new ArrayBlockingQueue<>(WORK_QUEUE_CAPACITY))) {
            System.out.println("인증 서버 실행 중 · " + LOCAL_ADDRESS + ":" + PORT);

            //지금 연결을 받는 스레드에 중단 요청이 들어오지 않았으면, 다음 연결도 받는다
            while (!Thread.currentThread().isInterrupted()) {
                // 새 연결이 들어올 때까지 기다렸다가 해당 클라이언트와 통신할 소켓을 받는다.
                Socket clientSocket = listener.accept();

                try {
                    // 스레드 풀이 작업 스레드에 맡기거나 대기열에 넣는다. main은 다음 연결을 받는다.
                    workers.execute(() -> handle(clientSocket, authService));
                } catch (RejectedExecutionException busy) {
                    // 작업 스레드와 대기열이 모두 차서 작업을 맡기지 못하면 이번 소켓을 닫는다.
                    clientSocket.close();
                }
            }
        }
    }

    // 연결 하나에서 명령 하나를 읽고 응답한다. 블록을 벗어나면 해당 연결을 닫는다.
    private static void handle(Socket clientSocket, AuthService authService) {
        try (clientSocket) {
            // 소켓에서 읽을 데이터가 오지 않을 때 최대 5초 동안 기다리도록 설정한다.
            clientSocket.setSoTimeout(READ_TIMEOUT_MILLIS);
            DataInputStream input = new DataInputStream(clientSocket.getInputStream());
            DataOutputStream output = new DataOutputStream(clientSocket.getOutputStream());

            // 첫 문자열은 요청 종류다. 그 뒤에 보낸 값은 각 요청의 처리 메서드에서 읽는다.
            String command = input.readUTF();
            switch (command) {
                case "SIGN_UP" -> handleSignUp(input, output, authService);
                case "LOGIN" -> handleLogin(input, output, authService);
                default -> {
                    output.writeBoolean(false);
                    output.writeUTF(AuthErrorCode.INVALID_INPUT.name());
                }
            }

            // 응답 작성을 마친 뒤 출력 스트림에 남은 데이터를 내보낸다.
            output.flush();
        } catch (SocketTimeoutException timeout) {
            System.err.println("인증 요청을 읽는 시간이 초과됐습니다.");
        } catch (IOException error) {
            System.err.println("인증 연결이 종료됐습니다.");
        }
    }

    // 이메일, 비밀번호, 표시 이름을 읽어 회원가입을 처리한다.
    private static void handleSignUp(DataInputStream input, DataOutputStream output,
                                     AuthService authService) throws IOException {
        String email = input.readUTF();
        String password = input.readUTF();
        String displayName = input.readUTF();

        SignUpRequest request = new SignUpRequest(email, password, displayName);
        var result = authService.signUp
        		
        		
        		(request);

        // 성공 여부를 먼저 쓴 뒤, 회원 번호 또는 오류 코드를 쓴다.
        output.writeBoolean(result.success());
        if (result.success()) {
            output.writeLong(result.memberId());
        } else {
            output.writeUTF(result.errorCode().name());
        }
    }

    // 이메일과 비밀번호를 읽어 로그인을 처리한다.
    private static void handleLogin(DataInputStream input, DataOutputStream output,
                                    AuthService authService) throws IOException {
        String email = input.readUTF();
        String password = input.readUTF();

        LoginRequest request = new LoginRequest(email, password);
        var result = authService.login(request);

        // 성공이면 회원 번호, 표시 이름, 토큰을 순서대로 쓴다. 실패면 오류 코드를 쓴다.
        output.writeBoolean(result.success());
        if (result.success()) {
            output.writeLong(result.memberId());
            output.writeUTF(result.displayName());
            output.writeUTF(result.sessionToken());
        } else {
            output.writeUTF(result.errorCode().name());
        }
    }
}
