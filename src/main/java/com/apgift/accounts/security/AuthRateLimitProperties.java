package com.apgift.accounts.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Limits for repeated authentication attempts under "app.security.rate-limit". Defaults are
 * safe for production; tests may raise the per-IP limits.
 */
@ConfigurationProperties(prefix = "app.security.rate-limit")
public record AuthRateLimitProperties(
        Integer loginPerIp, Duration loginPerIpWindow,
        Integer loginFailuresPerAccount, Duration loginLockout,
        Integer registerPerIp, Duration registerPerIpWindow,
        Integer forgotPasswordPerIp, Integer forgotPasswordPerAccount, Duration forgotPasswordWindow,
        Integer resetPasswordPerIp, Duration resetPasswordWindow,
        Integer passwordChangeFailures, Duration passwordChangeWindow,
        Integer refreshPerIp, Duration refreshPerIpWindow,
        Duration verificationResendCooldown, Integer verificationSendsPerHour, Integer verificationSendsPerPhonePerDay) {

    public AuthRateLimitProperties {
        loginPerIp = or(loginPerIp, 30);
        loginPerIpWindow = or(loginPerIpWindow, Duration.ofMinutes(15));
        loginFailuresPerAccount = or(loginFailuresPerAccount, 5);
        loginLockout = or(loginLockout, Duration.ofMinutes(15));
        registerPerIp = or(registerPerIp, 10);
        registerPerIpWindow = or(registerPerIpWindow, Duration.ofHours(1));
        forgotPasswordPerIp = or(forgotPasswordPerIp, 10);
        forgotPasswordPerAccount = or(forgotPasswordPerAccount, 3);
        forgotPasswordWindow = or(forgotPasswordWindow, Duration.ofHours(1));
        resetPasswordPerIp = or(resetPasswordPerIp, 20);
        resetPasswordWindow = or(resetPasswordWindow, Duration.ofHours(1));
        passwordChangeFailures = or(passwordChangeFailures, 5);
        passwordChangeWindow = or(passwordChangeWindow, Duration.ofMinutes(15));
        refreshPerIp = or(refreshPerIp, 300);
        refreshPerIpWindow = or(refreshPerIpWindow, Duration.ofMinutes(15));
        verificationResendCooldown = or(verificationResendCooldown, Duration.ofSeconds(60));
        verificationSendsPerHour = or(verificationSendsPerHour, 5);
        verificationSendsPerPhonePerDay = or(verificationSendsPerPhonePerDay, 10);
    }

    private static <T> T or(T value, T fallback) {
        return value == null ? fallback : value;
    }
}
