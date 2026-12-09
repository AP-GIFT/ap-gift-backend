package com.apgift.accounts.messaging;

/**
 * Sends transactional emails (password recovery). A real email provider adapter (SMTP or
 * API) is pending; implement this interface for it and select it with
 * app.messaging.email.provider.
 */
public interface EmailSender {

    DeliveryChannel channel();

    default boolean available() {
        return channel() != DeliveryChannel.NONE;
    }

    /** Sends the message or throws {@link MessageDeliveryException}. */
    void send(String toAddress, String subject, String body);
}
