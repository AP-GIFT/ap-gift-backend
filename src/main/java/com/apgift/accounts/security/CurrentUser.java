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

    public boolean isOwner() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_OWNER".equals(a.getAuthority()));
    }
}
