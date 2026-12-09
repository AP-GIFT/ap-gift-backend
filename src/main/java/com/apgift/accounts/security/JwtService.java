package com.apgift.accounts.security;

import com.apgift.accounts.user.User;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/**
 * Issues short-lived access tokens. Tokens are verified by the resource-server JwtDecoder,
 * which also requires the "sid" claim to name an active refresh session (see
 * {@link AccessTokenSessionValidator}), so logout and revocation take effect immediately.
 */
@Service
public class JwtService {

    /** Claim that links an access token to its refresh session. */
    public static final String SESSION_CLAIM = "sid";

    private final JwtEncoder encoder;
    private final SecurityProperties properties;
    private final Clock clock;

    public JwtService(JwtEncoder encoder, SecurityProperties properties, Clock clock) {
        this.encoder = encoder;
        this.properties = properties;
        this.clock = clock;
    }

    /** Token bound to a session. This is what sign-in and refresh use. */
    public IssuedToken issue(User user, UUID sessionId) {
        Instant now = Instant.now(clock);
        Instant expiresAt = now.plus(properties.jwt().expiration());
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(properties.jwt().issuer())
                .subject(String.valueOf(user.getId()))
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim(JwtConfig.ROLE_CLAIM, user.getRole().name());
        if (sessionId != null) {
            claims.claim(SESSION_CLAIM, sessionId.toString());
        }
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
        return new IssuedToken(token, expiresAt, properties.jwt().expiration().toSeconds());
    }

    /** Token without a session. It is always rejected by the API; kept for negative tests only. */
    public IssuedToken issue(User user) {
        return issue(user, null);
    }

    public record IssuedToken(String value, Instant expiresAt, long expiresInSeconds) {
    }
}
