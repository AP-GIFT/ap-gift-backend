package com.apgift.accounts.auth;

import com.apgift.accounts.security.AuthSessionProperties;
import com.apgift.common.exception.ApiException;
import com.apgift.config.AppProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Writes and reads the refresh-token cookie (HttpOnly, Secure, SameSite, limited to the
 * /api/v1/auth path) and protects the cookie-authenticated endpoints against cross-site
 * request forgery: the request must carry the {@value #CSRF_HEADER} header (which a
 * cross-site form cannot send and which forces a CORS pre-flight) and, when the browser
 * sends an Origin, it must be one of the allowed frontend origins.
 */
@Component
public class RefreshCookies {

    public static final String CSRF_HEADER = "X-Requested-With";

    private final AuthSessionProperties properties;
    private final AppProperties appProperties;

    public RefreshCookies(AuthSessionProperties properties, AppProperties appProperties) {
        this.properties = properties;
        this.appProperties = appProperties;
    }

    public void write(HttpServletResponse response, String refreshToken) {
        response.addHeader(HttpHeaders.SET_COOKIE, build(refreshToken, properties.absoluteTimeout()).toString());
    }

    public void clear(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, build("", Duration.ZERO).toString());
    }

    public String read(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (properties.cookieName().equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    /** Rejects requests that could come from another site. */
    public void assertSameSiteRequest(HttpServletRequest request) {
        String marker = request.getHeader(CSRF_HEADER);
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        boolean originAllowed = origin == null || appProperties.cors().allowedOrigins().contains(origin);
        if (marker == null || marker.isBlank() || !originAllowed) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CSRF_REJECTED", "The request was rejected.");
        }
    }

    private ResponseCookie build(String value, Duration maxAge) {
        ResponseCookie.ResponseCookieBuilder cookie = ResponseCookie.from(properties.cookieName(), value)
                .httpOnly(true)
                .secure(properties.cookieSecure())
                .sameSite(properties.cookieSameSite())
                .path(properties.cookiePath())
                .maxAge(maxAge);
        if (properties.cookieDomain() != null && !properties.cookieDomain().isBlank()) {
            cookie.domain(properties.cookieDomain());
        }
        return cookie.build();
    }
}
