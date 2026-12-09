package com.apgift.accounts.messaging;

/**
 * Sends text messages to Sri Lankan mobile numbers (+94...). A real SMS gateway adapter is
 * a pending business/provider decision; implement this interface for it and select it with
 * app.messaging.sms.provider.
 */
public interface SmsSender {

    DeliveryChannel channel();

    default boolean available() {
        return channel() != DeliveryChannel.NONE;
    }

    /** Sends the message or throws {@link MessageDeliveryException}. */
    void send(String normalizedPhone, String text);
}
