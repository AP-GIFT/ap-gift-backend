package com.apgift.finance.stripe;

import com.apgift.common.exception.ApiException;
import com.stripe.StripeClient;
import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Keeps the gateway off unless it has both sandbox credentials. */
@Component
public class StripeSandbox {

    private final StripeClient client;
    private final String webhookSecret;
    private final String frontend;

    public StripeSandbox(@Value("${STRIPE_ENABLED:false}") boolean enabled,
            @Value("${STRIPE_SECRET_KEY:}") String key, @Value("${STRIPE_WEBHOOK_SECRET:}") String webhookSecret,
            @Value("${app.messaging.frontend-base-url}") String frontend, Environment environment) {
        if (enabled) {
            if (environment.acceptsProfiles(Profiles.of("prod"))) {
                throw new IllegalStateException("Stripe sandbox cannot be enabled with the prod profile.");
            }
            if (!(key.startsWith("sk_test_") || key.startsWith("rk_test_") || key.startsWith("rkcs_test_"))
                    || !webhookSecret.startsWith("whsec_")) {
                throw new IllegalStateException("Stripe sandbox requires a test API key and a webhook signing secret.");
            }
            URI origin = URI.create(frontend);
            if (origin.getHost() == null || origin.getRawUserInfo() != null || origin.getRawQuery() != null
                    || origin.getRawFragment() != null || !origin.getPath().matches("/?")
                    || !("https".equals(origin.getScheme()) || "http".equals(origin.getScheme())
                    && ("localhost".equals(origin.getHost()) || "127.0.0.1".equals(origin.getHost())))) {
                throw new IllegalStateException("Stripe requires FRONTEND_BASE_URL to be the frontend origin.");
            }
        }
        this.client = enabled ? StripeClient.builder().setApiKey(key).setConnectTimeout(3000).setReadTimeout(6000)
                .setMaxNetworkRetries(1).build() : null;
        this.webhookSecret = webhookSecret;
        this.frontend = frontend.replaceFirst("/$", "");
    }

    public boolean enabled() {
        return client != null;
    }

    StripeClient client() {
        if (!enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "STRIPE_UNAVAILABLE",
                    "Card payment is currently unavailable. Please try again later.");
        }
        return client;
    }

    String webhookSecret() { return webhookSecret; }
    String frontend() { return frontend; }
}
