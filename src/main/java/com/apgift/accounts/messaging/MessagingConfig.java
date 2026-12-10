package com.apgift.accounts.messaging;

import java.util.Arrays;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Chooses the SMS and email adapters. Only "none" and "dev-log" exist until real providers
 * are chosen; "dev-log" is refused outside the dev and test profiles so production can
 * never pretend that a message was delivered.
 */
@Configuration
public class MessagingConfig {

    private static final Set<String> DEV_PROFILES = Set.of("dev", "test");

    @Bean
    DevMessageOutbox devMessageOutbox() {
        return new DevMessageOutbox();
    }

    @Bean
    SmsSender smsSender(MessagingProperties properties, DevMessageOutbox outbox, Environment environment) {
        return switch (properties.smsProvider()) {
            case "none" -> new UnavailableSmsSender();
            case "dev-log" -> requireDevProfile(environment, "SMS_PROVIDER", outbox).smsSender();
            default -> throw new IllegalStateException("Unknown SMS_PROVIDER '" + properties.smsProvider()
                    + "'. Supported: none, dev-log. A real SMS gateway adapter is not implemented yet.");
        };
    }

    @Bean
    EmailSender emailSender(MessagingProperties properties, DevMessageOutbox outbox, Environment environment) {
        return switch (properties.emailProvider()) {
            case "none" -> new UnavailableEmailSender();
            case "dev-log" -> requireDevProfile(environment, "EMAIL_PROVIDER", outbox).emailSender();
            default -> throw new IllegalStateException("Unknown EMAIL_PROVIDER '" + properties.emailProvider()
                    + "'. Supported: none, dev-log. A real email adapter is not implemented yet.");
        };
    }

    private static DevMessageOutbox requireDevProfile(Environment environment, String variable,
            DevMessageOutbox outbox) {
        boolean dev = Arrays.stream(environment.getActiveProfiles()).anyMatch(DEV_PROFILES::contains)
                || (environment.getActiveProfiles().length == 0
                        && Arrays.stream(environment.getDefaultProfiles()).anyMatch(DEV_PROFILES::contains));
        if (!dev) {
            throw new IllegalStateException(variable + "=dev-log is only allowed in the dev or test profile.");
        }
        return outbox;
    }

    /**
     * Used when no SMS provider is configured: the feature reports itself unavailable. SMS and email use separate
     * classes so that each bean implements only its own interface; one class implementing both made SmsSender
     * injection ambiguous when both providers were "none" (the production default), and the app failed to start.
     */
    static final class UnavailableSmsSender implements SmsSender {

        @Override
        public DeliveryChannel channel() {
            return DeliveryChannel.NONE;
        }

        @Override
        public void send(String normalizedPhone, String text) {
            throw new MessageDeliveryException("SMS_PROVIDER_NOT_CONFIGURED",
                    "Phone verification is not available yet. Please contact the shop.");
        }
    }

    /** Used when no email provider is configured: the feature reports itself unavailable. */
    static final class UnavailableEmailSender implements EmailSender {

        @Override
        public DeliveryChannel channel() {
            return DeliveryChannel.NONE;
        }

        @Override
        public void send(String toAddress, String subject, String body) {
            throw new MessageDeliveryException("EMAIL_PROVIDER_NOT_CONFIGURED",
                    "Password recovery by email is not available yet. Please contact the shop.");
        }
    }
}
