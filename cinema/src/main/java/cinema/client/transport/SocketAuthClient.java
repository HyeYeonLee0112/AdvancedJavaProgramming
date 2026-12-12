package cinema.client.transport;

import cinema.dto.auth.AuthErrorCode;
import cinema.dto.auth.LoginRequest;
import cinema.dto.auth.LoginResult;
import cinema.dto.auth.LogoutResult;
import cinema.dto.auth.SignUpRequest;
import cinema.dto.auth.SignUpResult;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;

// 인증 요청을 보낼 때마다 로컬 서버에 연결해 로그인·로그아웃·가입 결과를 처리함.
public final class SocketAuthClient implements AuthClient {
    private static final InetSocketAddress SERVER_ADDRESS = new InetSocketAddress("127.0.0.1", 5100);
    private static final int CONNECT_TIMEOUT_MILLIS = 2000;
    private static final int READ_TIMEOUT_MILLIS = 5000;
    private static final int MAX_FIELD_LENGTH = 254;

    // 일반 로그인 명령을 보냄.
    @Override
    public LoginResult login(LoginRequest request) {
        return requestLogin("LOGIN", request);
    }

    // 관리자 권한까지 검사하는 로그인 명령을 보냄.
    @Override
    public LoginResult loginAdmin(LoginRequest request) {
        return requestLogin("ADMIN_LOGIN", request);
    }

    // 두 로그인에서 같은 순서로 로그인 입력을 보내고 회원 정보와 토큰을 읽음.
    private LoginResult requestLogin(String command, LoginRequest request) {
        String[] fields = {request.email(), request.password()};
        boolean hasInvalidInput = hasInvalidField(fields);
        if (hasInvalidInput) {
            return loginFailure(AuthErrorCode.INVALID_INPUT);
        }

        // 응답 처리나 오류 처리로 메서드를 빠져나갈 때 이 요청의 소켓을 자동으로 정리함.
        try (Socket socket = new Socket()) {
            socket.connect(SERVER_ADDRESS, CONNECT_TIMEOUT_MILLIS);
            socket.setSoTimeout(READ_TIMEOUT_MILLIS);
            sendRequest(socket, command, fields);

            // 응답의 첫 값으로 성공 여부를 확인하고, 실패면 뒤에 오는 오류 코드를 확인함.
            DataInputStream input = new DataInputStream(socket.getInputStream());
            boolean loginSucceeded = input.readBoolean();
            if (loginSucceeded) {
                // 서버가 응답에 쓴 순서대로 회원 정보와 토큰을 추출함.
                long memberId = input.readLong();
                String displayName = input.readUTF();
                String sessionToken = input.readUTF();
                return new LoginResult(true, memberId, displayName, sessionToken, null);
            }
            return loginFailure(readErrorCode(input));
        } catch (SocketTimeoutException timeout) {
            return loginFailure(AuthErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return loginFailure(AuthErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException error) {
            return loginFailure(AuthErrorCode.SERVER_ERROR);
        }
    }

    // 세션 토큰을 보내고 서버의 폐기 결과를 읽음.
    @Override
    public LogoutResult logout(String sessionToken) {
        String[] fields = {sessionToken};
        boolean hasInvalidToken = hasInvalidField(fields) || sessionToken.isBlank();
        if (hasInvalidToken) {
            return logoutFailure(AuthErrorCode.INVALID_INPUT);
        }

        try (Socket socket = new Socket()) {
            socket.connect(SERVER_ADDRESS, CONNECT_TIMEOUT_MILLIS);
            socket.setSoTimeout(READ_TIMEOUT_MILLIS);
            sendRequest(socket, "LOGOUT", fields);

            // 로그아웃 성공 응답에는 성공 여부만 들어 있음.
            DataInputStream input = new DataInputStream(socket.getInputStream());
            boolean logoutSucceeded = input.readBoolean();
            if (logoutSucceeded) {
                return new LogoutResult(true, null);
            }
            return logoutFailure(readErrorCode(input));
        } catch (SocketTimeoutException timeout) {
            return logoutFailure(AuthErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return logoutFailure(AuthErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException error) {
            return logoutFailure(AuthErrorCode.SERVER_ERROR);
        }
    }

    // 이메일·비밀번호·표시 이름을 보내고, 서버가 발급한 회원 번호를 결과에 담아 반환함.
    @Override
    public SignUpResult signUp(SignUpRequest request) {
        String[] fields = {request.email(), request.password(), request.displayName()};
        boolean hasInvalidInput = hasInvalidField(fields);
        if (hasInvalidInput) {
            return signUpFailure(AuthErrorCode.INVALID_INPUT);
        }

        try (Socket socket = new Socket()) {
            socket.connect(SERVER_ADDRESS, CONNECT_TIMEOUT_MILLIS);
            socket.setSoTimeout(READ_TIMEOUT_MILLIS);
            sendRequest(socket, "SIGN_UP", fields);

            // 가입 성공 시 회원 번호 하나를, 실패 시 오류 코드를 응답에서 추출함.
            DataInputStream input = new DataInputStream(socket.getInputStream());
            boolean signUpSucceeded = input.readBoolean();
            if (signUpSucceeded) {
                long memberId = input.readLong();
                return new SignUpResult(true, memberId, null);
            }
            return signUpFailure(readErrorCode(input));
        } catch (SocketTimeoutException timeout) {
            return signUpFailure(AuthErrorCode.REQUEST_TIMEOUT);
        } catch (IOException error) {
            return signUpFailure(AuthErrorCode.NETWORK_ERROR);
        } catch (IllegalArgumentException error) {
            return signUpFailure(AuthErrorCode.SERVER_ERROR);
        }
    }

    // 연결을 열기 전에 전송할 값에 null이나 길이 제한을 넘는 문자열이 있는지 확인함.
    private static boolean hasInvalidField(String[] fields) {
        for (String field : fields) {
            boolean isInvalidField = field == null || field.length() > MAX_FIELD_LENGTH;
            if (isInvalidField) {
                return true;
            }
        }
        return false;
    }

    // 서버가 먼저 명령을 읽으므로 명령을 쓴 뒤 전달받은 순서대로 입력값을 전송함.
    private static void sendRequest(Socket socket, String command, String[] fields) throws IOException {
        DataOutputStream output = new DataOutputStream(socket.getOutputStream());
        output.writeUTF(command);
        for (String field : fields) {
            output.writeUTF(field);
        }

        // 요청을 모두 쓴 뒤 응답을 읽기 전에 출력 스트림을 플러시함.
        output.flush();
    }

    // 서버가 보낸 오류 코드 문자열을 클라이언트가 쓰는 AuthErrorCode 값으로 변환함.
    private static AuthErrorCode readErrorCode(DataInputStream input) throws IOException {
        String codeName = input.readUTF();
        return AuthErrorCode.valueOf(codeName);
    }

    // 로그인에 실패한 이유를 LoginResult에 담아 반환함.
    private static LoginResult loginFailure(AuthErrorCode code) {
        return new LoginResult(false, null, null, null, code);
    }

    // 로그아웃에 실패한 이유를 LogoutResult에 담아 반환함.
    private static LogoutResult logoutFailure(AuthErrorCode code) {
        return new LogoutResult(false, code);
    }

    // 회원가입에 실패한 이유를 SignUpResult에 담아 반환함.
    private static SignUpResult signUpFailure(AuthErrorCode code) {
        return new SignUpResult(false, null, code);
    }
}
