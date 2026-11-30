package cinema.server.auth;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.OptionalLong;
import java.util.concurrent.ConcurrentHashMap;

// 토큰을 키로 회원 번호와 만료 시각을 서버 메모리에 저장함.
// 로그인 후 30분 동안 세션을 유지하고, 서버가 재시작되면 다시 로그인해야 함.
final class SessionStore {
    private static final Duration TTL = Duration.ofMinutes(30);
    private final SecureRandom random = new SecureRandom();

    // 세션에 회원 번호와 만료 시각을 기록함.
    private record Session(long memberId, Instant expiresAt) {}

    // 토큰으로 세션을 조회할 수 있게 하고 여러 서버 작업 스레드가 같은 저장소를 공유함.
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();

    // 만료된 세션을 정리하고 회원에게 새 토큰을 발급함.
    String issue(long memberId) {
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
        // 토큰에 연결된 회원 번호와 만료 시각을 서버 메모리에 저장함.
        sessions.put(token, new Session(memberId, now.plus(TTL)));
        return token;
    }

    // 유효한 토큰에 연결된 회원 번호를 반환하고, 토큰이 없거나 만료됐으면 빈 결과를 반환함.
    OptionalLong findMember(String token) {
        boolean isTokenMissing = token == null || token.isBlank();
        if (isTokenMissing) {
            return OptionalLong.empty();
        }

        Session session = sessions.get(token);
        boolean isSessionMissing = session == null;
        if (isSessionMissing) {
            return OptionalLong.empty();
        }

        boolean isSessionExpired = !session.expiresAt().isAfter(Instant.now());
        if (isSessionExpired) {
            // 아직 조회 당시의 세션이 저장돼 있을 때만 해당 항목을 삭제함.
            sessions.remove(token, session);
            return OptionalLong.empty();
        }

        return OptionalLong.of(session.memberId());
    }

    // 로그아웃 때 받은 토큰을 세션 저장소에서 제거함.
    void revoke(String token) {
        boolean hasToken = token != null;
        if (hasToken) {
            sessions.remove(token);
        }
    }
}
