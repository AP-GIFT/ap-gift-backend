package com.apgift.config;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Stops the "prod" profile from starting with development-only settings (final integration review). The dev profile
 * is the default for local work, so a deployment must set SPRING_PROFILES_ACTIVE=prod; this check makes a wrong
 * production configuration fail at start-up instead of silently exposing Swagger, insecure cookies, example delivery
 * data, a localhost CORS origin or a localhost database.
 */
@Component
@Profile("prod")
class ProductionSafetyCheck {

    private final Environment env;

    ProductionSafetyCheck(Environment env) {
        this.env = env;
    }

    @EventListener(ApplicationStartedEvent.class)
    void verify() {
        List<String> problems = new ArrayList<>(problems(env));
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Unsafe production configuration: " + String.join("; ", problems));
        }
    }

    static List<String> problems(Environment env) {
        List<String> problems = new ArrayList<>();
        for (String p : env.getActiveProfiles()) {
            if (p.equals("dev") || p.equals("test")) {
                problems.add("the " + p + " profile must not be active together with prod");
            }
        }
        if (env.getProperty("springdoc.swagger-ui.enabled", Boolean.class, false)
                || env.getProperty("springdoc.api-docs.enabled", Boolean.class, false)) {
            problems.add("Swagger/OpenAPI must be disabled");
        }
        if (!env.getProperty("app.security.session.cookie-secure", Boolean.class, true)
                || !env.getProperty("app.personalization.cookie-secure", Boolean.class, true)) {
            problems.add("REFRESH_COOKIE_SECURE and CART_COOKIE_SECURE must be true (HTTPS)");
        }
        if (env.getProperty("app.delivery.dev-fixtures", Boolean.class, false)) {
            problems.add("DELIVERY_DEV_FIXTURES must be false");
        }
        String demo = env.getProperty("app.demo.seed", "false").trim();
        if (!demo.isEmpty() && !demo.equalsIgnoreCase("false") && !demo.equalsIgnoreCase("off")) {
            problems.add("DEMO_SEED must not be set (demo data is for local demos only)");
        }
        if ("dev-log".equalsIgnoreCase(env.getProperty("app.messaging.sms-provider", ""))
                || "dev-log".equalsIgnoreCase(env.getProperty("app.messaging.email-provider", ""))) {
            problems.add("SMS_PROVIDER/EMAIL_PROVIDER=dev-log is development only");
        }
        String origins = env.getProperty("app.cors.allowed-origins", "");
        if (origins.isBlank() || origins.contains("localhost") || origins.contains("127.0.0.1") || origins.contains("*")) {
            problems.add("CORS_ALLOWED_ORIGINS must list the deployed frontend origin(s) only");
        }
        String db = env.getProperty("spring.datasource.url", "");
        if (db.contains("//localhost") || db.contains("//127.0.0.1")) {
            problems.add("DB_URL points to localhost");
        }
        if (!env.getProperty("app.messaging.frontend-base-url", "").startsWith("https://")) {
            problems.add("FRONTEND_BASE_URL must be the https:// address of the deployed frontend");
        }
        return problems;
    }
}
