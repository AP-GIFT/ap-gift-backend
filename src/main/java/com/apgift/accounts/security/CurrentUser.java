package com.apgift.accounts.security;

import com.apgift.common.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Public way for every module to identify the signed-in user. Always take the user id
 * from here (the verified token), never from a request parameter or body, so a
 * customer can only reach their own records.
 */
@Component
public class CurrentUser {

    /** The signed-in user's id, or 401 if the request is not authenticated with a JWT. */
    public long id() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwtAuth) {
            try {
                return Long.parseLong(jwtAuth.getToken().getSubject());
            } catch (NumberFormatException ignored) {
                // fall through to 401
            }
        }
        throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication is required.");
    }

    /** The refresh session behind the current access token, or null. */
    public java.util.UUID sessionId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwtAuth) {
            String sid = jwtAuth.getToken().getClaimAsString(JwtService.SESSION_CLAIM);
            try {
                return sid == null ? null : java.util.UUID.fromString(sid);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        return null;
    }

    public boolean isOwner() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_OWNER".equals(a.getAuthority()));
    }
}
