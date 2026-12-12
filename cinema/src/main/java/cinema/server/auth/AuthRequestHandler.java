package cinema.server.auth;

import cinema.dto.auth.AuthErrorCode;
import cinema.dto.auth.LoginRequest;
import cinema.dto.auth.LoginResult;
import cinema.dto.auth.SignUpRequest;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

// 소켓에서 인증 요청을 읽고 AuthService가 반환한 결과를 소켓에 씀.
public final class AuthRequestHandler {
    private final AuthService authService;

    // 별도로 생성한 핸들러에서도 기존 인증 요청을 처리할 수 있게 함
    public AuthRequestHandler() {
        this(new AuthService());
    }

    // 로그인에서 발급한 세션을 결제 진입 요청도 확인할 수 있도록 인증 서비스를 공유함
    public AuthRequestHandler(AuthService authService) {
        this.authService = authService;
    }

    // 이메일, 비밀번호, 표시 이름을 읽어 회원가입을 처리함.
    public void signUp(DataInputStream input, DataOutputStream output) throws IOException {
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

    // 이메일과 비밀번호로 일반 로그인을 처리함.
    public void login(DataInputStream input, DataOutputStream output) throws IOException {
        LoginRequest request = readLoginRequest(input);
        LoginResult result = authService.login(request);
        writeLoginResult(output, result);
    }

    // 이메일과 비밀번호로 관리자 권한까지 확인하고 로그인 결과를 씀.
    public void loginAdmin(DataInputStream input, DataOutputStream output) throws IOException {
        LoginRequest request = readLoginRequest(input);
        LoginResult result = authService.loginAdmin(request);
        writeLoginResult(output, result);
    }

    // 로그아웃 요청의 토큰을 읽고 기존 인증 서비스에서 세션을 폐기함.
    public void logout(DataInputStream input, DataOutputStream output) throws IOException {
        String token = input.readUTF();
        boolean missingToken = token.isBlank();
        if (missingToken) {
            output.writeBoolean(false);
            output.writeUTF(AuthErrorCode.INVALID_INPUT.name());
            return;
        }

        // 이미 폐기한 토큰으로 다시 요청해도 같은 성공을 응답함.
        authService.logout(token);
        output.writeBoolean(true);
    }

    // 두 로그인 명령의 입력을 이메일과 비밀번호 순서로 읽음.
    private static LoginRequest readLoginRequest(DataInputStream input) throws IOException {
        String email = input.readUTF();
        String password = input.readUTF();
        return new LoginRequest(email, password);
    }

    // 성공 여부 다음에 회원 번호·표시 이름·토큰 또는 오류 코드를 씀.
    private static void writeLoginResult(DataOutputStream output, LoginResult result) throws IOException {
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
