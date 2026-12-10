package com.apgift.quotations.quotation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class QuotationDtos {

    private QuotationDtos() {
    }

    // ------------------------------------------------------------------ requests

    /**
     * One quotation line. {@code sourceItemReference} links it to the customer's requested item. {@code substitution}
     * identifies owner-proposed alternatives and added sourcing items.
     */
    public record ItemInput(
            @Size(max = 80) String sourceItemReference,
            Long variantId,
            @Size(max = 200) String title,
            @NotNull @Min(1) @Max(999) Integer quantity,
            @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal unitPrice,
            @Size(max = 500) String note) {

        public Object substitution() {
                // TODO Auto-generated method stub
                throw new UnsupportedOperationException("Unimplemented method 'substitution'");
        }
    }

    public record ChargeInput(
            @NotNull ChargeType type,
            @Size(max = 120) String label,
            @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal amount) {
    }

    public record DraftRequest(
            @NotNull @Size(max = 50) List<@Valid ItemInput> items,
            @NotNull @Size(max = 20) List<@Valid ChargeInput> charges,
            LocalDate proposedDeliveryDate,
            @Min(0) @Max(60) Integer extraPreparationDays,
            @Size(max = 1000) String ownerMessage,
            Long version) {
    }

    public record SendRequest(LocalDate validUntil, Long version) {
    }

    public record DecisionRequest(
            @NotNull DecisionType decision,
            @NotNull @Min(1) Integer versionNumber,
            @Size(max = 1000) String message) {
    }

    // ------------------------------------------------------------------ views

    /** Owner-only stock and catalog check of a line (never shown to customers). */
    public record Availability(boolean tracked, Integer available, boolean sufficient, boolean sellable,
            String message) {
    }

    public record ItemView(int lineNumber, String sourceItemReference, Long productId, Long variantId, String title,
            Integer requestedQuantity, int quantity, BigDecimal unitPrice, BigDecimal lineTotal,
            boolean substitution, String note, Availability availability) {
    }

    public record ChargeView(String type, String label, BigDecimal amount) {
    }

    public record DecisionView(String decision, String message, Instant decidedAt) {
    }

    /**
     * One quotation version. {@code displayStatus} adds EXPIRED to the stored status. {@code current} marks the
     * version the customer may decide on (the open sent version that has not expired).
     */
    public record QuotationView(long id, String reference, String orderReference, int versionNumber, String status,
            String displayStatus, boolean current, BigDecimal itemsSubtotal, BigDecimal chargesTotal,
            BigDecimal deliveryCharge, BigDecimal total, String currency, LocalDate proposedDeliveryDate,
            int extraPreparationDays, LocalDate validUntil, String ownerMessage, Integer basedOnVersion,
            Instant sentAt, Instant decidedAt, List<ItemView> items, List<ChargeView> charges, DecisionView decision,
            boolean canEdit, boolean canDecide, long version) {
    }

    public record OwnerQuotations(String orderReference, String orderType, String orderStatus,
            boolean canCreateVersion, String createBlockedReason, List<QuotationView> quotations) {
    }

    public record CustomerQuotations(String orderReference, String orderStatus, LocalDate requestedDeliveryDate,
            String paymentMethod, QuotationView current, List<QuotationView> versions) {
    }

    public record LineCheck(int lineNumber, String title, boolean ok, String message) {
    }

    /** Result of "Check Availability" and of the checks run again before sending and acceptance. */
    public record ValidationView(boolean ok, boolean deliveryOk, String deliveryMessage, LocalDate earliestDate,
            BigDecimal areaDeliveryCharge, List<LineCheck> lines) {
    }
}
