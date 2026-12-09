package com.apgift.accounts.messaging;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Development/test-only adapter for both SMS and email. Messages are written to the server
 * log (clearly marked) and the last message per recipient is kept in memory for automated
 * tests. Nothing is delivered to a real person, so a code read from here never proves that
 * a customer owns a phone number. The application refuses to start with this adapter
 * outside the dev and test profiles.
 */
public class DevMessageOutbox {

    private static final Logger log = LoggerFactory.getLogger(DevMessageOutbox.class);

    private final Map<String, String> lastMessages = new ConcurrentHashMap<>();

    /** SMS adapter backed by this outbox. */
    SmsSender smsSender() {
        return new SmsSender() {
            @Override
            public DeliveryChannel channel() {
                return DeliveryChannel.DEV_LOG;
            }

            @Override
            public void send(String normalizedPhone, String text) {
                recordSms(normalizedPhone, text);
            }
        };
    }

    /** Email adapter backed by this outbox. */
    EmailSender emailSender() {
        return new EmailSender() {
            @Override
            public DeliveryChannel channel() {
                return DeliveryChannel.DEV_LOG;
            }

            @Override
            public void send(String toAddress, String subject, String body) {
                recordEmail(toAddress, subject, body);
            }
        };
    }

    private void recordSms(String normalizedPhone, String text) {
        lastMessages.put(normalizedPhone, text);
        log.info("[DEV ONLY - NOT SENT] SMS to {}: {}", normalizedPhone, text);
    }

    private void recordEmail(String toAddress, String subject, String body) {
        lastMessages.put(toAddress, body);
        log.info("[DEV ONLY - NOT SENT] Email to {} ({}): {}", toAddress, subject, body);
    }

    /** Last message sent to the phone number or email address (tests only). */
    public Optional<String> lastMessageTo(String recipient) {
        return Optional.ofNullable(lastMessages.get(recipient));
    }
}
