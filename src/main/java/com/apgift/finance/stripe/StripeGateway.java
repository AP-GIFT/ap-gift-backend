package com.apgift.finance.stripe;

import com.apgift.common.exception.ApiException;
import com.apgift.finance.stripe.StripeAttempts.Attempt;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.checkout.Session;
import com.stripe.net.RequestOptions;
import com.stripe.net.Webhook;
import com.stripe.param.checkout.SessionCreateParams;
import com.stripe.param.checkout.SessionRetrieveParams;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class StripeGateway {

    private static final Logger LOG = LoggerFactory.getLogger(StripeGateway.class);
    private static final String ATTEMPT_ID = "apgift_attempt";

    private final StripeSandbox sandbox;
    private final JsonMapper json;

    public StripeGateway(StripeSandbox sandbox, JsonMapper json) {
        this.sandbox = sandbox;
        this.json = json;
    }

    public Session create(Attempt attempt, String reference) {
        String orderUrl = sandbox.frontend() + "/account/orders/" + reference;
        var price = SessionCreateParams.LineItem.PriceData.builder()
                .setCurrency("lkr").setUnitAmount(attempt.amountMinor())
                .setProductData(SessionCreateParams.LineItem.PriceData.ProductData.builder()
                        .setName("AP Gift order " + reference).build()).build();
        var params = SessionCreateParams.builder()
                .setMode(SessionCreateParams.Mode.PAYMENT)
                .setClientReferenceId(reference)
                .putMetadata(ATTEMPT_ID, attempt.id().toString())
                .setSuccessUrl(orderUrl + "?payment=returned")
                .setCancelUrl(orderUrl + "?payment=cancelled")
                .setExpiresAt(attempt.expiresAt().getEpochSecond())
                .addAllowedPaymentMethodType(SessionCreateParams.AllowedPaymentMethodType.CARD)
                .addLineItem(SessionCreateParams.LineItem.builder().setPriceData(price).setQuantity(1L).build())
                .setAdaptivePricing(SessionCreateParams.AdaptivePricing.builder().setEnabled(false).build())
                .setBrandingSettings(SessionCreateParams.BrandingSettings.builder()
                        .setBackgroundColor("#fcf8f2").setButtonColor("#a33d58")
                        .setBorderStyle(SessionCreateParams.BrandingSettings.BorderStyle.ROUNDED)
                        .setDisplayName("AP Gift & Teddy Bears").build())
                .build();
        var options = RequestOptions.builder().setIdempotencyKey("apgift-checkout:" + attempt.id()).build();
        try {
            return sandbox.client().v1().checkout().sessions().create(params, options);
        } catch (StripeException ex) {
            throw unavailable(ex);
        }
    }

    public Session retrieve(String id) {
        try {
            var params = SessionRetrieveParams.builder().addExpand("payment_intent.latest_charge").build();
            return sandbox.client().v1().checkout().sessions().retrieve(id, params);
        } catch (StripeException ex) {
            throw unavailable(ex);
        }
    }

    /** The signed payload only selects a session. Financial fields come from a fresh Stripe API retrieval. */
    public Optional<String> signedSessionId(String body, String signature) {
        sandbox.client();
        try {
            var event = Webhook.constructEvent(body, signature, sandbox.webhookSecret());
            if (!Boolean.FALSE.equals(event.getLivemode())
                    || !("checkout.session.completed".equals(event.getType())
                    || "checkout.session.expired".equals(event.getType()))) {
                return Optional.empty();
            }
            var object = json.readTree(body).path("data").path("object");
            String id = object.path("id").asText("");
            if (!id.startsWith("cs_test_") || parseAttempt(object.path("metadata").path(ATTEMPT_ID).asText("")).isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(id);
        } catch (SignatureVerificationException | RuntimeException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "STRIPE_WEBHOOK_INVALID", "Invalid Stripe webhook.");
        }
    }

    public Optional<UUID> attemptId(Session session) {
        return parseAttempt(session.getMetadata() == null ? null : session.getMetadata().get(ATTEMPT_ID));
    }

    private static Optional<UUID> parseAttempt(String value) {
        try {
            return value == null ? Optional.empty() : Optional.of(UUID.fromString(value));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    private static ApiException unavailable(StripeException ex) {
        LOG.warn("Stripe sandbox request failed (request ID {}, status {}, code {}).",
                ex.getRequestId(), ex.getStatusCode(), ex.getCode());
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "STRIPE_UNAVAILABLE",
                "Stripe is temporarily unavailable. Please try again from your order.");
    }
}
