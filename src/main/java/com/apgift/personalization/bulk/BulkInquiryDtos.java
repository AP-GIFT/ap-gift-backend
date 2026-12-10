package com.apgift.personalization.bulk;

import com.apgift.personalization.cart.CartDtos.FileRef;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public final class BulkInquiryDtos {

    private BulkInquiryDtos() {
    }

    /** Draft fields are optional while drafting; submission checks the required ones. */
    public record BulkInquiryRequest(@Size(max = 120) String organizationName,
            @Email @Size(max = 254) String contactEmail, @Size(max = 20) String contactPhone, Long categoryId,
            @Size(max = 1000) String requestedProducts, @Min(1) @Max(100000) Integer quantity,
            LocalDate preferredDate, @Size(max = 120) String deliveryArea,
            @Positive @Digits(integer = 10, fraction = 2) BigDecimal budget, @Size(max = 1000) String requirements,
            UUID referenceImageId) {
    }

    public record BulkInquiryView(UUID id, String reference, String status, String organizationName,
            String contactEmail, String contactPhone, Long categoryId, String categoryName, String requestedProducts,
            Integer quantity, LocalDate preferredDate, String deliveryArea, BigDecimal budget, String requirements,
            FileRef referenceImage, Instant submittedAt, Instant updatedAt) {
    }

    /** {@code sundayDeliveries} mirrors the Module 8 owner setting (Sundays selectable when true). */
    public record BulkInquiryRules(int minimumQuantity, LocalDate earliestPreferredDate, int minLeadWorkingDays,
            boolean sundayDeliveries) {
    }
}
