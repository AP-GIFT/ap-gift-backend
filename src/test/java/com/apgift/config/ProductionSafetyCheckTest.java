package com.apgift.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ProductionSafetyCheckTest {

    private static MockEnvironment safe() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("springdoc.swagger-ui.enabled", "false")
                .withProperty("springdoc.api-docs.enabled", "false")
                .withProperty("app.security.session.cookie-secure", "true")
                .withProperty("app.personalization.cookie-secure", "true")
                .withProperty("app.delivery.dev-fixtures", "false")
                .withProperty("app.messaging.sms-provider", "none")
                .withProperty("app.messaging.email-provider", "none")
                .withProperty("app.cors.allowed-origins", "https://shop.example.com")
                .withProperty("spring.datasource.url", "jdbc:postgresql://ep-x-pooler.aws.neon.tech/neondb?sslmode=require")
                .withProperty("app.messaging.frontend-base-url", "https://shop.example.com");
        env.setActiveProfiles("prod");
        return env;
    }

    @Test
    void safeProductionSettingsPass() {
        assertThat(ProductionSafetyCheck.problems(safe())).isEmpty();
    }

    @Test
    void developmentSettingsAreRefused() {
        MockEnvironment env = safe()
                .withProperty("springdoc.swagger-ui.enabled", "true")
                .withProperty("app.security.session.cookie-secure", "false")
                .withProperty("app.delivery.dev-fixtures", "true")
                .withProperty("app.demo.seed", "true")
                .withProperty("app.messaging.sms-provider", "dev-log")
                .withProperty("app.cors.allowed-origins", "http://localhost:5173")
                .withProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/ap_gift")
                .withProperty("app.messaging.frontend-base-url", "http://localhost:5173");
        env.setActiveProfiles("prod", "dev");
        assertThat(ProductionSafetyCheck.problems(env)).hasSize(9);
    }
}
