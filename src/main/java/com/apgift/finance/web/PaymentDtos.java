package com.apgift.finance.web;

import com.apgift.finance.api.PaymentMethod;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/** HTTP request and response bodies for Module 7 Part A. */
public final class PaymentDtos {

    private PaymentDtos() {
    }

    /**
     * Public checkout option (GET /payment-methods). Bank account details are never listed here: they are shown only
     * for the customer's own confirmed order.
     */
    public record PaymentMethodResponse(PaymentMethod code, String name, String description, String note) {
    }

    /** Owner view (GET /admin/settings/payments). */
    public record PaymentSettingsResponse(List<MethodSetting> methods, BankDetails bankDetails,
            boolean manualVerificationRequired, long version, Instant updatedAt, String updatedBy,
            List<String> warnings) {
    }

    public record MethodSetting(PaymentMethod code, String name, String description, boolean enabled) {
    }

    public record BankDetails(String bankName, String branch, String accountHolder, String accountNumber,
            String instructions) {
    }

    /**
     * PATCH body: omitted fields keep their value; a blank text field clears it. version is required (409 STALE_DATA
     * when outdated).
     */
    public record PaymentSettingsPatch(
            Boolean codEnabled,
            Boolean bankTransferEnabled,
            @Size(max = 100) String bankName,
            @Size(max = 100) String branch,
            @Size(max = 120) String accountHolder,
            @Size(max = 40) @Pattern(regexp = "^$|^[0-9][0-9 -]{3,38}[0-9]$",
                    message = "Use digits, spaces or dashes (5 to 40 characters).") String accountNumber,
            @Size(max = 1000) String instructions,
            @NotNull Long version) {
    }
}
