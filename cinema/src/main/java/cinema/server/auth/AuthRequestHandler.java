package cinema.server.auth;

import cinema.dto.auth.LoginRequest;
import cinema.dto.auth.SignUpRequest;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

// 소켓에서 인증 요청을 읽고 AuthService가 반환한 결과를 소켓에 씀.
public final class AuthRequestHandler {
    private final AuthService authService = new AuthService();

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

    // 이메일과 비밀번호를 읽어 로그인을 처리함.
    public void login(DataInputStream input, DataOutputStream output) throws IOException {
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
