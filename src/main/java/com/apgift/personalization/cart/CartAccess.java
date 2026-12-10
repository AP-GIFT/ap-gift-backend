package com.apgift.personalization.cart;

import com.apgift.accounts.security.CurrentUser;
import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.ApiException;
import com.apgift.common.web.ApiPaths;
import com.apgift.config.AppProperties;
import com.apgift.personalization.config.PersonalizationProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Who is using a cart. A guest is identified only by a random 256-bit token in an HttpOnly, SameSite=Lax cookie
 * (the database stores its SHA-256 hash, never the token). A signed-in customer is identified by the verified
 * access token. The owner account cannot use carts. Changing requests must carry the X-Requested-With header and,
 * when the browser sends one, an allowed Origin, so another site cannot change a cart through the cookie.
 */
@Component
public class CartAccess {

    public static final String COOKIE = "apg_cart";
    private static final String CSRF_HEADER = "X-Requested-With";

    private final CurrentUser currentUser;
    private final PersonalizationProperties properties;
    private final AppProperties appProperties;

    public CartAccess(CurrentUser currentUser, PersonalizationProperties properties, AppProperties appProperties) {
        this.currentUser = currentUser;
        this.properties = properties;
        this.appProperties = appProperties;
    }

    /** The signed-in customer's id, null for a guest. 403 for the owner. */
    public Long customerIdOrNull() {
        Long userId = AuditLogService.currentActor().userId();
        if (userId == null) {
            return null;
        }
        if (currentUser.isOwner()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CART_NOT_FOR_OWNER",
                    "The owner account cannot use a shopping cart. Sign in as a customer.");
        }
        return userId;
    }

    /** The signed-in customer's id, or 401 LOGIN_REQUIRED for guests. */
    public long requireCustomer() {
        Long id = customerIdOrNull();
        if (id == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "LOGIN_REQUIRED",
                    "Please log in or register to continue. Your cart is kept.");
        }
        return id;
    }

    public String readGuestToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (COOKIE.equals(cookie.getName()) && cookie.getValue() != null && cookie.getValue().length() >= 40
                    && cookie.getValue().length() <= 64) {
                return cookie.getValue();
            }
        }
        return null;
    }

    public void writeGuestToken(HttpServletResponse response, String token) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(token, properties.guestCartTtl()).toString());
    }

    public void clearGuestToken(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
    }

    /** Rejects state-changing requests that could come from another site. */
    public void assertSameSite(HttpServletRequest request) {
        String marker = request.getHeader(CSRF_HEADER);
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        boolean originAllowed = origin == null || appProperties.cors().allowedOrigins().contains(origin);
        if (marker == null || marker.isBlank() || !originAllowed) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CSRF_REJECTED", "The request was rejected.");
        }
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE, value).httpOnly(true).secure(properties.cookieSecure()).sameSite(properties.cookieSameSite())
                .path(ApiPaths.V1).maxAge(maxAge).build();
    }
}
