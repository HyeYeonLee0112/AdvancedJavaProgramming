package cinema.server.auth;

import cinema.dto.admin.AdminErrorCode;
import cinema.dto.auth.AuthErrorCode;
import cinema.dto.auth.LoginRequest;
import cinema.dto.auth.LoginResult;
import cinema.dto.auth.SignUpRequest;
import cinema.dto.auth.SignUpResult;
import cinema.server.auth.SessionStore.SessionType;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.regex.Pattern;

// 회원 저장, 비밀번호 검증, 관리자 권한 확인과 세션 발급을 처리함.
public final class AuthService {

    private final MemberDao members = new MemberDao();
    private final PasswordHasher passwords = new PasswordHasher();
    private final SessionStore sessions = new SessionStore();

    // 이 프로젝트에서 허용하는 이메일 형식을 미리 컴파일함.
    private static final Pattern EMAIL =
            Pattern.compile("[a-z0-9._%+-]+@[a-z0-9-]+(?:\\.[a-z0-9-]+)+");

    // 미등록 이메일의 로그인 시도도 비밀번호를 계산할 수 있도록 별도의 솔트를 준비함.
    private final byte[] absentMemberSalt = passwords.newSalt();

    // 가입 입력을 검사하고 비밀번호 해시를 저장한 뒤 새 회원 번호를 반환함.
    public SignUpResult signUp(SignUpRequest request) {
        String email = normalizeEmail(request.email());
        // 표시 이름이 없으면 빈 문자열을 쓰고, 값이 있으면 앞뒤 공백을 제거함.
        String displayName = request.displayName();
        String name = "";
        boolean hasDisplayName = displayName != null;
        if (hasDisplayName) {
            name = displayName.strip();
        }

        String password = request.password();

        // DB를 호출하기 전에 이메일, 비밀번호, 표시 이름의 입력 조건을 검사함.
        boolean hasInvalidSignUpInput = !validEmail(email)
                || !validPassword(password)
                || name.isEmpty()
                || name.length() > 50;
        if (hasInvalidSignUpInput) {
            return new SignUpResult(false, null, AuthErrorCode.INVALID_INPUT);
        }

        try {
            byte[] salt = passwords.newSalt();
            byte[] hash = passwords.derive(password, salt, PasswordHasher.ITERATIONS);
            // 로그인할 때 같은 조건으로 계산할 수 있도록 해시, 솔트, 반복 횟수를 함께 저장함.
            long id = members.insert(email, name, salt, hash, PasswordHasher.ITERATIONS);
            return new SignUpResult(true, id, null);
        } catch (SQLException error) {
            // 이 INSERT에서 MySQL의 중복 키 오류가 발생하면 이미 가입한 이메일로 처리함.
            boolean isDuplicateEmail = error.getErrorCode() == 1062;
            if (isDuplicateEmail) {
                return new SignUpResult(false, null, AuthErrorCode.EMAIL_ALREADY_EXISTS);
            }
            return new SignUpResult(false, null, AuthErrorCode.SERVER_ERROR);
        } catch (GeneralSecurityException error) {
            return new SignUpResult(false, null, AuthErrorCode.SERVER_ERROR);
        }
    }

    // 일반 로그인에서 비밀번호를 확인하고 세션 토큰을 발급함.
    public LoginResult login(LoginRequest request) {
        return loginWithRoleCheck(request, SessionType.CUSTOMER);
    }

    // 관리자 로그인에서 비밀번호와 관리자 권한을 모두 확인함.
    public LoginResult loginAdmin(LoginRequest request) {
        return loginWithRoleCheck(request, SessionType.ADMIN);
    }

    // 비밀번호 검증을 공유하고 관리자 로그인일 때만 토큰 발급 전에 권한을 확인함.
    private LoginResult loginWithRoleCheck(LoginRequest request, SessionType type) {
        String email = normalizeEmail(request.email());
        String password = request.password();
        boolean hasInvalidLoginInput = !validEmail(email) || !validPassword(password);
        if (hasInvalidLoginInput) {
            return loginFailure(AuthErrorCode.INVALID_INPUT);
        }

        try {
            // 조회 결과가 비어 있으면 null을 사용하고, DB 오류는 아래 catch에서 처리함.
            var member = members.findByEmail(email).orElse(null);
            boolean isMemberMissing = member == null;
            if (isMemberMissing) {
                // 미등록 이메일도 비밀번호를 계산해, 응답 시간으로 가입 여부를 짐작하기 어렵게 함.
                passwords.derive(password, absentMemberSalt, PasswordHasher.ITERATIONS);
                return loginFailure(AuthErrorCode.INVALID_CREDENTIALS);
            }

            // 입력한 비밀번호를 가입 당시 저장한 솔트와 반복 횟수로 다시 계산함.
            byte[] actual = passwords.derive(password, member.salt(), member.iterations());
            // 표준 라이브러리의 MessageDigest.isEqual로 저장된 해시와 방금 계산한 해시를 비교함.
            boolean isPasswordMismatch = !MessageDigest.isEqual(member.hash(), actual);
            if (isPasswordMismatch) {
                return loginFailure(AuthErrorCode.INVALID_CREDENTIALS);
            }

            // 비밀번호를 확인한 뒤 관리자 로그인에 필요한 권한을 검사함.
            boolean lacksAdminRole = type == SessionType.ADMIN && !member.admin();
            if (lacksAdminRole) {
                return loginFailure(AuthErrorCode.ACCESS_DENIED);
            }

            // 관리자 계정도 일반 로그인으로 들어오면 일반 세션만 발급함
            String token = sessions.issue(member.id(), type);
            return new LoginResult(true, member.id(), member.displayName(), token, null);
        } catch (SQLException | GeneralSecurityException error) {
            // DB 작업과 해시 계산에서 발생한 예외를 서버 오류 응답으로 변환함.
            return loginFailure(AuthErrorCode.SERVER_ERROR);
        }
    }

    // 유효한 토큰의 회원 번호를 조회하고, 찾지 못하면 빈 결과를 반환함.
    public OptionalLong findSessionMember(String token) {
        var session = sessions.findValid(token);
        boolean hasNoSession = session.isEmpty();
        if (hasNoSession) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(session.orElseThrow().memberId());
    }

    // 유효한 관리자 로그인 세션과 DB의 현재 관리자 권한을 모두 요구함
    public Optional<AdminErrorCode> requireAdmin(String token) {
        var session = sessions.findValid(token);
        boolean hasNoSession = session.isEmpty();
        if (hasNoSession) {
            return Optional.of(AdminErrorCode.SESSION_EXPIRED);
        }

        var current = session.orElseThrow();
        boolean isCustomerLogin = current.type() != SessionType.ADMIN;
        if (isCustomerLogin) {
            return Optional.of(AdminErrorCode.ACCESS_DENIED);
        }

        try {
            // 토큰을 발급한 뒤 권한을 회수한 회원도 차단할 수 있도록 DB를 다시 확인함.
            boolean hasAdminRole = members.hasAdminRole(current.memberId());
            if (!hasAdminRole) {
                return Optional.of(AdminErrorCode.ACCESS_DENIED);
            }
            return Optional.empty();
        } catch (SQLException | IllegalStateException error) {
            return Optional.of(AdminErrorCode.SERVER_ERROR);
        }
    }

    // 로그아웃한 회원의 토큰을 세션 저장소에서 제거함.
    public void logout(String token) {
        sessions.revoke(token);
    }

    // 이메일 앞뒤 공백을 제거하고 조회와 저장에 사용할 소문자 형태로 변환함.
    private static String normalizeEmail(String email) {
        return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
    }

    // 이메일이 최대 254자이고 프로젝트에서 허용하는 형식인지 확인함.
    private static boolean validEmail(String email) {
        return email.length() <= 254 && EMAIL.matcher(email).matches();
    }

    // 비밀번호에 공백 외 문자가 있는지 확인하고 9~128자 길이 제한을 적용함.
    private static boolean validPassword(String password) {
        return password != null && !password.isBlank()
                && password.length() >= 9 && password.length() <= 128;
    }

    // 오류 코드를 담은 공통 로그인 실패 응답을 생성함.
    private static LoginResult loginFailure(AuthErrorCode code) {
        return new LoginResult(false, null, null, null, code);
    }

}
