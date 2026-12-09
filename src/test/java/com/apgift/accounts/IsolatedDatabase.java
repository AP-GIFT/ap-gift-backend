package com.apgift.accounts;

import java.util.UUID;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * Shared settings for integration tests that need PostgreSQL. Only a localhost TEST_DB_URL
 * is accepted (enforced with @EnabledIfEnvironmentVariable on each class), so tests never
 * touch Neon or any shared database. Rate limits per IP are raised because every MockMvc
 * request comes from 127.0.0.1; per-account limits keep their production values.
 */
final class IsolatedDatabase {

    static final String LOCAL_ONLY = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1)[:/].*";

    private IsolatedDatabase() {
    }

    static void register(DynamicPropertyRegistry registry, String url) {
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.flyway.url", () -> url);
        registry.add("spring.datasource.username", () -> System.getenv("TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("TEST_DB_PASSWORD"));
        registry.add("app.security.jwt.secret", () -> UUID.randomUUID() + "-" + UUID.randomUUID());
        registry.add("app.security.owner.email", () -> "");
        registry.add("app.security.owner.password", () -> "");
        registry.add("app.security.rate-limit.login-per-ip", () -> "100000");
        registry.add("app.security.rate-limit.register-per-ip", () -> "100000");
        registry.add("app.security.rate-limit.forgot-password-per-ip", () -> "100000");
        registry.add("app.security.rate-limit.reset-password-per-ip", () -> "100000");
        registry.add("app.messaging.sms-provider", () -> "dev-log");
        registry.add("app.messaging.email-provider", () -> "dev-log");
        registry.add("app.storage.directory", () -> System.getProperty("java.io.tmpdir") + "/apgift-test-uploads");
    }
}
