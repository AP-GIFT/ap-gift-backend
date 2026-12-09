package com.apgift.accounts.auth.dto;

import java.time.Instant;

/** Returned by register and login. Send the token as "Authorization: Bearer {accessToken}". */
public record AuthResponse(
        String accessToken,
        String tokenType,
        Instant expiresAt,
        long expiresIn,
        UserResponse user) {
}
