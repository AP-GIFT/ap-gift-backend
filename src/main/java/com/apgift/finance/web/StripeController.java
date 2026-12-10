package com.apgift.finance.web;

import com.apgift.accounts.security.CurrentUser;
import com.apgift.common.ratelimit.RateLimiter;
import com.apgift.common.web.ApiPaths;
import com.apgift.finance.api.StripeCheckoutService;
import com.apgift.finance.api.StripeCheckoutService.Checkout;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(ApiPaths.V1)
public class StripeController {

    private final StripeCheckoutService checkout;
    private final CurrentUser user;
    private final RateLimiter rateLimiter;

    public StripeController(StripeCheckoutService checkout, CurrentUser user, RateLimiter rateLimiter) {
        this.checkout = checkout;
        this.user = user;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/orders/{reference}/stripe-checkout")
    @PreAuthorize("hasRole('CUSTOMER')")
    public Checkout checkout(@PathVariable String reference, @RequestParam(defaultValue = "true") boolean start) {
        long customer = user.id();
        rateLimiter.consume("stripe-checkout", Long.toString(customer), 20, Duration.ofMinutes(1),
                "STRIPE_RATE_LIMIT", "Too many payment requests. Please try again shortly.");
        return checkout.checkout(reference, customer, start);
    }

    @PostMapping("/webhooks/stripe")
    public ResponseEntity<Void> webhook(@RequestBody byte[] payload, @RequestHeader("Stripe-Signature") String signature) {
        checkout.webhook(new String(payload, StandardCharsets.UTF_8), signature);
        return ResponseEntity.noContent().build();
    }
}
