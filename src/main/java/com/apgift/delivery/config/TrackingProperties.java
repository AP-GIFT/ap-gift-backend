package com.apgift.delivery.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Public order tracking limits ({@code app.delivery.tracking}). Defaults follow Module 1's phone verification: six-digit
 * codes valid for 10 minutes with 5 attempts, and a short-lived tracking authorization afterwards.
 */
@ConfigurationProperties(prefix = "app.delivery.tracking")
public record TrackingProperties(Duration codeLifetime, Integer maxAttempts, Duration accessLifetime,
        Integer lookupsPerIpPer15Min, Integer lookupsPerReferencePerHour, Integer confirmsPerIpPer15Min) {

    public TrackingProperties {
        codeLifetime = codeLifetime == null ? Duration.ofMinutes(10) : codeLifetime;
        maxAttempts = maxAttempts == null ? 5 : maxAttempts;
        accessLifetime = accessLifetime == null ? Duration.ofMinutes(30) : accessLifetime;
        lookupsPerIpPer15Min = lookupsPerIpPer15Min == null ? 10 : lookupsPerIpPer15Min;
        lookupsPerReferencePerHour = lookupsPerReferencePerHour == null ? 5 : lookupsPerReferencePerHour;
        confirmsPerIpPer15Min = confirmsPerIpPer15Min == null ? 30 : confirmsPerIpPer15Min;
    }
}
