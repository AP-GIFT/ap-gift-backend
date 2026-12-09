package com.apgift.accounts.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * "app.messaging": which delivery adapters are active.
 *
 * @param smsProvider     none (default, verification unavailable) or dev-log (dev/test profiles only)
 * @param emailProvider   none (default, password recovery unavailable) or dev-log (dev/test profiles only)
 * @param frontendBaseUrl base URL used to build links in messages, for example https://shop.example
 */
@ConfigurationProperties(prefix = "app.messaging")
public record MessagingProperties(String smsProvider, String emailProvider, String frontendBaseUrl) {

    public MessagingProperties {
        smsProvider = smsProvider == null || smsProvider.isBlank() ? "none" : smsProvider.trim().toLowerCase();
        emailProvider = emailProvider == null || emailProvider.isBlank() ? "none"
                : emailProvider.trim().toLowerCase();
        frontendBaseUrl = frontendBaseUrl == null || frontendBaseUrl.isBlank() ? "http://localhost:5173"
                : frontendBaseUrl.replaceAll("/+$", "");
    }
}
