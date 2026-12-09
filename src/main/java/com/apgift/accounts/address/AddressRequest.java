package com.apgift.accounts.address;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Create or replace a saved address. */
public record AddressRequest(
        @NotBlank @Size(max = 40) String label,
        @NotBlank @Size(min = 2, max = 100) String recipientName,
        @NotBlank
        @Pattern(regexp = "^\\s*(\\+94|0094|94|0)?[\\s\\-]?[1-9]\\d(?:[\\s\\-]?\\d){7}\\s*$",
                message = "must be a valid Sri Lankan phone number, for example 0771234567")
        String recipientPhone,
        @NotBlank @Size(max = 200) String addressLine1,
        @Size(max = 200) String addressLine2,
        @NotBlank @Size(max = 100) String city,
        @NotBlank @Size(max = 60) String district,
        @Pattern(regexp = "^\\s*(\\d{5})?\\s*$", message = "must be a 5-digit postal code") String postalCode,
        @Size(max = 300) String deliveryNotes,
        Boolean makeDefault) {
}
