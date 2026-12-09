package com.apgift.accounts.session;

import com.apgift.accounts.security.AuthSessionProperties;
import com.apgift.common.exception.ApiException;
import com.apgift.common.util.SecureTokens;
import com.apgift.common.web.ClientInfo;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Rotating, revocable refresh sessions. The raw refresh token (256 random bits) only ever
 * exists in the HttpOnly cookie; the database stores its SHA-256 hash.
 *
 * <p>Every refresh replaces the token. Presenting an already-rotated token after the short
 * grace period is treated as theft: the whole session is revoked.
 */
@Service
public class AuthSessionService {

    public static final String REASON_LOGOUT = "LOGOUT";
    public static final String REASON_REVOKED_BY_USER = "REVOKED_BY_USER";
    public static final String REASON_PASSWORD_CHANGED = "PASSWORD_CHANGED";
    public static final String REASON_PASSWORD_RESET = "PASSWORD_RESET";
    public static final String REASON_TOKEN_REUSE = "TOKEN_REUSE";
    public static final String REASON_DATABASE_RESTORED = "DATABASE_RESTORED";

    private static final int TOKEN_BYTES = 32;

    private final AuthSessionRepository sessions;
    private final AuthSessionProperties properties;
    private final Clock clock;

    public AuthSessionService(AuthSessionRepository sessions, AuthSessionProperties properties, Clock clock) {
        this.sessions = sessions;
        this.properties = properties;
        this.clock = clock;
    }

    /** Starts a session after a successful sign-in or registration. */
    @Transactional
    public StartedSession start(long userId, ClientInfo client) {
        Instant now = Instant.now(clock);
        String raw = SecureTokens.urlToken(TOKEN_BYTES);
        AuthSession session = sessions.save(new AuthSession(userId, SecureTokens.sha256Hex(raw), now,
                now.plus(properties.idleTimeout()), now.plus(properties.absoluteTimeout()), client.userAgent(),
                client.ipAddress()));
        return new StartedSession(session, raw);
    }

    /** Exchanges a refresh token for a new one. Throws 401 when the session cannot continue. */
    @Transactional(noRollbackFor = ApiException.class)
    public StartedSession rotate(String rawToken, ClientInfo client) {
        if (rawToken == null || rawToken.isBlank() || rawToken.length() > 200) {
            throw invalid();
        }
        Instant now = Instant.now(clock);
        String hash = SecureTokens.sha256Hex(rawToken);
        Optional<AuthSession> current = sessions.findByTokenHash(hash);
        if (current.isEmpty()) {
            Optional<AuthSession> rotated = sessions.findFirstByPreviousTokenHash(hash);
            if (rotated.isPresent()) {
                AuthSession session = rotated.get();
                boolean withinGrace = session.getRotatedAt() != null
                        && now.isBefore(session.getRotatedAt().plus(properties.rotationGrace()));
                if (withinGrace && session.isActive(now)) {
                    // Another tab refreshed a moment ago and the browser already holds the new cookie.
                    throw new ApiException(HttpStatus.CONFLICT, "REFRESH_CONFLICT",
                            "The session was just refreshed. Try again.");
                }
                session.revoke(now, REASON_TOKEN_REUSE);
            }
            throw invalid();
        }
        AuthSession session = current.get();
        if (!session.isActive(now)) {
            throw invalid();
        }
        String raw = SecureTokens.urlToken(TOKEN_BYTES);
        session.rotate(SecureTokens.sha256Hex(raw), now, now.plus(properties.idleTimeout()), client.userAgent(),
                client.ipAddress());
        return new StartedSession(session, raw);
    }

    /** Ends the session that owns the refresh token, if any. Never fails. */
    @Transactional
    public Optional<AuthSession> revokeByToken(String rawToken, String reason) {
        if (rawToken == null || rawToken.isBlank() || rawToken.length() > 200) {
            return Optional.empty();
        }
        Optional<AuthSession> session = sessions.findByTokenHash(SecureTokens.sha256Hex(rawToken));
        session.ifPresent(s -> s.revoke(Instant.now(clock), reason));
        return session;
    }

    @Transactional
    public void revokeById(UUID sessionId, String reason) {
        sessions.findByPublicId(sessionId).ifPresent(s -> s.revoke(Instant.now(clock), reason));
    }

    /** Ends one of the user's own sessions. 404 when it is not theirs. */
    @Transactional
    public void revokeOwn(long userId, UUID sessionId) {
        AuthSession session = sessions.findByPublicIdAndUserId(sessionId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND",
                        "Session not found."));
        session.revoke(Instant.now(clock), REASON_REVOKED_BY_USER);
    }

    @Transactional
    public int revokeAllForUser(long userId, String reason) {
        return sessions.revokeAllForUser(userId, Instant.now(clock), reason);
    }

    @Transactional
    public int revokeOthersForUser(long userId, UUID keepSessionId, String reason) {
        if (keepSessionId == null) {
            return revokeAllForUser(userId, reason);
        }
        return sessions.revokeOthersForUser(userId, keepSessionId, Instant.now(clock), reason);
    }

    /** After a database restore every restored session must sign in again. */
    @Transactional
    public int revokeEverySession(String reason) {
        return sessions.revokeAll(Instant.now(clock), reason);
    }

    @Transactional(readOnly = true)
    public List<AuthSession> activeSessions(long userId) {
        return sessions.findActiveByUserId(userId, Instant.now(clock));
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "SESSION_EXPIRED",
                "Your session has ended. Please sign in again.");
    }

    /** A session plus the raw refresh token to put in the cookie (never logged or stored). */
    public record StartedSession(AuthSession session, String refreshToken) {
    }
}
