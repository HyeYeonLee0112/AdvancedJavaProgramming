package cinema.server;

import cinema.dto.auth.AuthErrorCode;
import cinema.dto.auth.LoginRequest;
import cinema.dto.auth.SignUpRequest;
import cinema.server.auth.AuthService;

import cinema.protocol.MovieProtocol;
import cinema.server.movie.MovieRequestHandler;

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

// 클라이언트 연결을 받아 인증 요청을 처리하고 응답을 보냄.
// 서버를 열고 요청 종류에 맞는 처리 코드로 넘김
public final class ServerMain {
    private static final String LOCAL_ADDRESS = "127.0.0.1";
    private static final int PORT = 5100;
    // 요청을 동시에 처리할 작업 스레드를 4개로 제한함.
    private static final int WORKER_COUNT = 4;

    // accept()가 가져가기 전 연결을 기다리게 할 대기열 크기를 운영체제에 요청함.
    private static final int CONNECTION_BACKLOG = 16;
    // accept()로 받은 연결 중 작업 스레드를 기다리는 요청을 최대 16개 보관함.
    private static final int WORK_QUEUE_CAPACITY = 16;

    private static final int READ_TIMEOUT_MILLIS = 5000;

    // 들어오는 연결을 하나씩 받고 각 연결의 처리를 작업 스레드에 맡김.
    public static void main(String[] args) throws IOException {
        InetAddress loopback = InetAddress.getByName(LOCAL_ADDRESS);

        //서버가 실행되는 동안 모든 작업 스레드가 같은 서비스/핸들러를 공유함
        //1. 인증서비스: 인증 서비스와 세션 저장소를 공유함.
        AuthService authService = new AuthService();

        //2. 영화 정보 요청 핸들러
        MovieRequestHandler movieHandler = new MovieRequestHandler();

        //3. 소켓 통신으로 들어온 요청(가입/로그인/영화 정보 요청...)에 맞게 처리 코드로 넘김
        try (ServerSocket listener = new ServerSocket(PORT, CONNECTION_BACKLOG, loopback);
             ThreadPoolExecutor workers = new ThreadPoolExecutor(
                     WORKER_COUNT, WORKER_COUNT, 0, TimeUnit.SECONDS,
                     new ArrayBlockingQueue<>(WORK_QUEUE_CAPACITY))) {
            System.out.println("인증 서버 실행 중 · " + LOCAL_ADDRESS + ":" + PORT);

            // 연결을 받는 스레드에 중단 요청이 있는지 반복을 시작할 때마다 확인함.
            while (!Thread.currentThread().isInterrupted()) {
                // 새 연결이 들어올 때까지 기다렸다가 해당 클라이언트와 통신할 소켓을 받음.
                Socket clientSocket = listener.accept();

                try {
                    // 스레드 풀에 처리를 맡기고 main은 다음 연결을 받는 데 집중함.
                    workers.execute(() -> handle(clientSocket, authService, movieHandler));
                } catch (RejectedExecutionException busy) {
                    // 작업 스레드와 대기열이 모두 차서 처리를 맡기지 못하면 이번 소켓을 닫음.
                    clientSocket.close();
                }
            }
        }
    }

    // 연결 하나에서 명령 하나를 읽고 응답한 뒤, try 블록이 끝날 때 소켓을 닫음.
    private static void handle(Socket clientSocket, AuthService authService, MovieRequestHandler movieHandler) {
        try (clientSocket) {
            // 소켓에서 읽을 데이터가 오지 않을 때 최대 5초 동안 기다리도록 설정함.
            clientSocket.setSoTimeout(READ_TIMEOUT_MILLIS);
            DataInputStream input = new DataInputStream(clientSocket.getInputStream());
            DataOutputStream output = new DataOutputStream(clientSocket.getOutputStream());

            // 첫 문자열로 요청 종류를 확인하고, 이어지는 입력값은 각 처리 메서드에서 읽음.
            String command = input.readUTF();
            switch (command) {
                case "SIGN_UP" -> handleSignUp(input, output, authService);
                case "LOGIN" -> handleLogin(input, output, authService);
                case MovieProtocol.LIST_MOVIES -> movieHandler.listMovies(output);
                case MovieProtocol.GET_MOVIE -> movieHandler.getMovie(input, output);
                default -> {
                    output.writeBoolean(false);
                    output.writeUTF(AuthErrorCode.INVALID_INPUT.name());
                }
            }

            // 응답 작성을 마친 뒤 출력 스트림에 남은 데이터를 내보냄.
            output.flush();
        } catch (SocketTimeoutException timeout) {
            System.err.println("인증 요청을 읽는 시간이 초과됐습니다.");
        } catch (IOException error) {
            System.err.println("인증 연결이 종료됐습니다.");
        }
    }

    // 이메일, 비밀번호, 표시 이름을 읽어 회원가입을 처리함.
    private static void handleSignUp(DataInputStream input, DataOutputStream output,
                                     AuthService authService) throws IOException {
        String email = input.readUTF();
        String password = input.readUTF();
        String displayName = input.readUTF();

        SignUpRequest request = new SignUpRequest(email, password, displayName);
        var result = authService.signUp(request);

        // 성공 여부를 먼저 쓰고, 그 결과에 따라 회원 번호 또는 오류 코드를 씀.
        boolean signUpSucceeded = result.success();
        output.writeBoolean(signUpSucceeded);
        if (signUpSucceeded) {
            output.writeLong(result.memberId());
        } else {
            output.writeUTF(result.errorCode().name());
        }
    }

    // 이메일과 비밀번호를 읽어 로그인을 처리함.
    private static void handleLogin(DataInputStream input, DataOutputStream output,
                                    AuthService authService) throws IOException {
        String email = input.readUTF();
        String password = input.readUTF();

        LoginRequest request = new LoginRequest(email, password);
        var result = authService.login(request);

        // 성공 여부를 먼저 쓰고, 성공이면 회원 번호·표시 이름·토큰을, 실패면 오류 코드를 씀.
        boolean loginSucceeded = result.success();
        output.writeBoolean(loginSucceeded);
        if (loginSucceeded) {
            output.writeLong(result.memberId());
            output.writeUTF(result.displayName());
            output.writeUTF(result.sessionToken());
        } else {
            output.writeUTF(result.errorCode().name());
        }
    }
}
