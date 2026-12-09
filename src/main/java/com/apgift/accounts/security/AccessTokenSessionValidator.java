package com.apgift.accounts.security;

import com.apgift.accounts.session.AuthSessionRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Accepts an access token only while its refresh session ("sid") is active and the
 * account is ACTIVE. Makes logout, session revocation, password reset and account
 * disabling effective immediately instead of when the token expires.
 */
@Component
public class AccessTokenSessionValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error INVALID =
            new OAuth2Error("invalid_token", "The session has ended", null);

    private final AuthSessionRepository sessions;
    private final Clock clock;

    public AccessTokenSessionValidator(AuthSessionRepository sessions, Clock clock) {
        this.sessions = sessions;
        this.clock = clock;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        String sid = token.getClaimAsString(JwtService.SESSION_CLAIM);
        if (sid == null) {
            return OAuth2TokenValidatorResult.failure(INVALID);
        }
        try {
            UUID sessionId = UUID.fromString(sid);
            long userId = Long.parseLong(token.getSubject());
            if (sessions.isActiveForActiveUser(sessionId, userId, Instant.now(clock))) {
                return OAuth2TokenValidatorResult.success();
            }
        } catch (IllegalArgumentException ignored) {
            // malformed sid or subject
        }
        return OAuth2TokenValidatorResult.failure(INVALID);
    }
}
