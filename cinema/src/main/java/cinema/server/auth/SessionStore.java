package cinema.server.auth;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

// 토큰마다 회원 번호와 로그인 유형, 만료 시각을 서버 메모리에 저장함.
// 로그인 후 30분 동안 세션을 유지하고, 서버가 재시작되면 다시 로그인해야 함.
final class SessionStore {
    private static final Duration TTL = Duration.ofMinutes(30);
    private final SecureRandom random = new SecureRandom();

    // 계정의 현재 권한과 별개로 토큰을 발급한 로그인 절차를 구분함
    enum SessionType {
        CUSTOMER, // 일반 로그인으로 발급한 세션을 나타냄
        ADMIN     // 관리자 로그인에서 권한을 확인하고 발급한 세션을 나타냄
    }

    // 한 계정으로 두 종류의 로그인을 해도 각 토큰의 유형은 발급 당시 값으로 유지함
    record Session(long memberId, SessionType type, Instant expiresAt) {}

    // 토큰으로 세션을 조회할 수 있게 하고 여러 서버 작업 스레드가 같은 저장소를 공유함.
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();

    // 만료된 세션을 정리하고 회원에게 새 토큰을 발급함.
    String issue(long memberId, SessionType type) {
        Instant now = Instant.now();

        // 토큰과 세션을 담은 항목을 순회하고, 만료 조건이 true인 항목을 삭제함.
        sessions.entrySet().removeIf(entry -> {
            Session session = entry.getValue();
            Instant expiresAt = session.expiresAt();
            // 만료 시각이 현재 시각보다 뒤에 있는 세션을 유효한 것으로 판단함.
            boolean stillValid = expiresAt.isAfter(now);
            return !stillValid;
        });

        byte[] randomBytes = new byte[32];
        random.nextBytes(randomBytes);
        // 무작위 바이트를 소켓으로 전달할 수 있는 문자열로 변환함.
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
        sessions.put(token, new Session(memberId, type, now.plus(TTL)));
        return token;
    }

    // 고객과 관리자가 같은 만료 규칙으로 검증된 세션을 조회하도록 함
    Optional<Session> findValid(String token) {
        boolean isTokenMissing = token == null || token.isBlank();
        if (isTokenMissing) {
            return Optional.empty();
        }

        Session session = sessions.get(token);
        boolean isSessionMissing = session == null;
        if (isSessionMissing) {
            return Optional.empty();
        }

        boolean isSessionExpired = !session.expiresAt().isAfter(Instant.now());
        if (isSessionExpired) {
            // 아직 조회 당시의 세션이 저장돼 있을 때만 해당 항목을 삭제함.
            sessions.remove(token, session);
            return Optional.empty();
        }

        return Optional.of(session);
    }

    // 로그아웃 때 받은 토큰을 세션 저장소에서 제거함.
    void revoke(String token) {
        boolean hasToken = token != null;
        if (hasToken) {
            sessions.remove(token);
        }
    }
}
