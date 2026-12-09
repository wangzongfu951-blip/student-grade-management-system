package edu.grades.identity;

import edu.grades.platform.Actor;
import edu.grades.platform.ApiException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** 单进程会话，服务端控制过期与主动撤销。 */
@Service
class SessionService {
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int ENCODED_BYTES = 43;
    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

    private final AccountService accounts;
    private final Duration ttl;
    private final Clock clock;
    private final SecretKeySpec signingKey;
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentMap<String, Session> sessions = new ConcurrentHashMap<>();

    SessionService(AccountService accounts, ObjectProvider<Clock> clocks,
                   @Value("${grade.session-secret}") String secret,
                   @Value("${grade.session-ttl:PT8H}") Duration ttl) {
        byte[] key = secret.getBytes(StandardCharsets.UTF_8);
        if (key.length < 32) {
            throw new IllegalArgumentException("SESSION_SECRET 必须至少有 32 字节");
        }
        if (ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("grade.session-ttl 必须大于 0");
        }
        this.accounts = accounts;
        this.ttl = ttl;
        this.clock = clocks.getIfAvailable(Clock::systemUTC);
        this.signingKey = new SecretKeySpec(key, HMAC_ALGORITHM);
    }

    String issue(Actor actor) {
        byte[] nonce = new byte[32];
        random.nextBytes(nonce);
        String id = BASE64_URL.encodeToString(nonce);
        // Cookie 只携带随机标识及签名，用户 ID 和过期时间留在服务端。
        sessions.put(id, new Session(actor.id(), clock.instant().plus(ttl)));
        return id + "." + sign(id);
    }

    Actor requireActor(String token) {
        String id = verify(token);
        Session session = id == null ? null : sessions.get(id);
        if (session == null) {
            throw unauthenticated();
        }
        if (!session.expiresAt().isAfter(clock.instant())) {
            sessions.remove(id, session);
            throw unauthenticated();
        }
        return accounts.findEnabledActor(session.userId()).orElseThrow(() -> {
            sessions.remove(id, session);
            return unauthenticated();
        });
    }

    void revoke(String token) {
        String id = verify(token);
        if (id != null) {
            sessions.remove(id);
        }
    }

    @Scheduled(fixedDelay = 60_000)
    void removeExpiredSessions() {
        // 没有后续请求的过期会话也需要释放。
        Instant now = clock.instant();
        sessions.values().removeIf(session -> !session.expiresAt().isAfter(now));
    }

    private String verify(String token) {
        if (token == null || token.length() != ENCODED_BYTES * 2 + 1 || token.charAt(ENCODED_BYTES) != '.') {
            return null;
        }
        String id = token.substring(0, ENCODED_BYTES);
        byte[] signature = token.substring(ENCODED_BYTES + 1).getBytes(StandardCharsets.US_ASCII);
        byte[] expected = sign(id).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(signature, expected) ? id : null;
    }

    private String sign(String id) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(signingKey);
            return BASE64_URL.encodeToString(mac.doFinal(id.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("无法计算会话签名", exception);
        }
    }

    static ApiException unauthenticated() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_UNAUTHENTICATED", "请重新登录");
    }

    private record Session(long userId, Instant expiresAt) {
    }
}
