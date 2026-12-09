package com.apgift.accounts.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Refresh-session settings under "app.security.session".
 *
 * @param idleTimeout      a session ends when its refresh token is not used for this long (default 14 days)
 * @param absoluteTimeout  maximum lifetime of a session, however often it is refreshed (default 30 days)
 * @param rotationGrace    a just-rotated token presented again within this time (parallel tabs) is
 *                         rejected without revoking the session (default 30 seconds)
 * @param cookieName       HttpOnly cookie that carries the refresh token
 * @param cookiePath       the cookie is only sent to this path (the auth endpoints)
 * @param cookieSecure     Secure flag; keep true outside local http development
 * @param cookieSameSite   Strict, Lax or None (None requires Secure and a cross-site deployment)
 * @param cookieDomain     optional cookie domain; empty means host-only
 */
@ConfigurationProperties(prefix = "app.security.session")
public record AuthSessionProperties(Duration idleTimeout, Duration absoluteTimeout, Duration rotationGrace,
        String cookieName, String cookiePath, Boolean cookieSecure, String cookieSameSite, String cookieDomain) {

    public AuthSessionProperties {
        idleTimeout = idleTimeout == null ? Duration.ofDays(14) : idleTimeout;
        absoluteTimeout = absoluteTimeout == null ? Duration.ofDays(30) : absoluteTimeout;
        rotationGrace = rotationGrace == null ? Duration.ofSeconds(30) : rotationGrace;
        cookieName = cookieName == null || cookieName.isBlank() ? "apg_refresh" : cookieName;
        cookiePath = cookiePath == null || cookiePath.isBlank() ? "/api/v1/auth" : cookiePath;
        cookieSecure = cookieSecure == null ? Boolean.TRUE : cookieSecure;
        cookieSameSite = cookieSameSite == null || cookieSameSite.isBlank() ? "Lax" : cookieSameSite;
        if (!cookieSameSite.equals("Strict") && !cookieSameSite.equals("Lax") && !cookieSameSite.equals("None")) {
            throw new IllegalStateException("REFRESH_COOKIE_SAMESITE must be Strict, Lax or None");
        }
        if (cookieSameSite.equals("None") && !cookieSecure) {
            throw new IllegalStateException("REFRESH_COOKIE_SAMESITE=None requires REFRESH_COOKIE_SECURE=true");
        }
    }
}
