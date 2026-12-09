package com.apgift.accounts.auth.dto;

/**
 * What the sign-in screens can offer right now. "DEV_LOG" means a development adapter
 * writes messages to the server log: nothing reaches a real phone or mailbox.
 */
public record AuthCapabilitiesResponse(
        boolean phoneVerificationAvailable,
        String phoneVerificationChannel,
        boolean passwordResetAvailable,
        String passwordResetChannel,
        long accessTokenLifetimeSeconds,
        int verificationCodeLength) {
}
