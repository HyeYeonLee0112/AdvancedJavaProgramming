package cinema.server.auth;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class PasswordHasher {
    // 새 비밀번호를 저장할 때 사용할 PBKDF2 반복 횟수를 지정함.
    static final int ITERATIONS = 600_000;
    private final SecureRandom random = new SecureRandom();

    // 비밀번호 계산에 사용할 솔트를 무작위 바이트 16개로 생성함.
    byte[] newSalt() {
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        return salt;
    }

    // 비밀번호, 솔트, 반복 횟수로 PBKDF2 결과 바이트 배열을 계산함.
    byte[] derive(String password, byte[] salt, int iterations)
            throws GeneralSecurityException {
        // PBEKeySpec에 넘길 비밀번호 문자 배열을 생성함.
        char[] chars = password.toCharArray();

        // 결과 길이를 256비트로 지정함.
        PBEKeySpec spec = new PBEKeySpec(chars, salt, iterations, 256);

        // 지정한 알고리즘으로 계산한 키를 바이트 배열로 반환함.
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
        } finally {
            // 계산의 성공 여부와 관계없이 작업에 사용한 비밀번호 문자 배열을 지움.
            spec.clearPassword();
            Arrays.fill(chars, '\0');
        }
    }
}
