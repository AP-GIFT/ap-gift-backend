package com.apgift.accounts.profile;

import java.time.Instant;

/** Read-only snapshot of the signed-in user's account for the overview screen. */
public record AccountSummaryResponse(
        Instant memberSince,
        boolean phoneVerified,
        long savedAddressCount,
        int maxAddresses,
        int activeSessionCount) {
}
