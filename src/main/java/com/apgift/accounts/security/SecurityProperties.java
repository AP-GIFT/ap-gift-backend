package com.apgift.accounts.security;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings under "app.security". All secrets come from environment variables (or the
 * git-ignored .env file); nothing secret has a default value.
 *
 * @param jwt   access-token settings
 * @param owner optional one-time provisioning of the single OWNER account
 */
@ConfigurationProperties(prefix = "app.security")
public record SecurityProperties(Jwt jwt, Owner owner) {

    public SecurityProperties {
        if (jwt == null) {
            jwt = new Jwt(null, null, null);
        }
        if (owner == null) {
            owner = new Owner(null, null, null, null);
        }
    }

    /**
     * @param secret     HMAC key (JWT_SECRET), at least 32 bytes; the app refuses to start without it
     * @param expiration access-token lifetime (JWT_EXPIRATION), default 15 minutes
     * @param issuer     "iss" claim written and required on every token
     */
    public record Jwt(String secret, Duration expiration, String issuer) {

        public static final int MIN_SECRET_BYTES = 32;

        public Jwt {
            if (expiration == null) {
                expiration = Duration.ofMinutes(15);
            }
            if (issuer == null || issuer.isBlank()) {
                issuer = "ap-gift-backend";
            }
        }

        byte[] secretBytes() {
            if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
                throw new IllegalStateException("JWT_SECRET must be set and at least " + MIN_SECRET_BYTES
                        + " bytes long (for example: openssl rand -base64 48).");
            }
            return secret.getBytes(StandardCharsets.UTF_8);
        }
    }

    /** OWNER_EMAIL, OWNER_PASSWORD, OWNER_FULL_NAME, OWNER_PHONE. Used only while no owner exists. */
    public record Owner(String email, String password, String fullName, String phone) {

        boolean isConfigured() {
            return email != null && !email.isBlank();
        }
    }
}
