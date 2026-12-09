package com.apgift.orders.web;

import com.apgift.finance.api.PaymentContracts.PaymentSummary;
import com.apgift.finance.api.PaymentContracts.ProofView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request and response bodies of the Module 4 order API. Money is a JSON string; unknown amounts are null. */
public final class OrderDtos {

    private OrderDtos() {
    }

    static final String PHONE = "^\\+?[0-9 ()-]{9,20}$";

    // ------------------------------------------------------------------ checkout request

    public record ContactInput(@NotBlank @Size(max = 120) String fullName,
            @NotBlank @Pattern(regexp = PHONE, message = "must be a valid phone number") String phone,
            @Email @Size(max = 254) String email) {
    }

    /** sameAsCustomer: the customer is the recipient (name and phone come from the contact details). */
    public record RecipientInput(boolean sameAsCustomer, @Size(max = 120) String name,
            @Pattern(regexp = PHONE, message = "must be a valid phone number") String phone,
            @Size(max = 250) String giftMessage) {
    }

    public record AddressInput(@NotBlank @Size(max = 200) String addressLine1, @Size(max = 200) String addressLine2,
            @NotBlank @Size(max = 100) String city, @NotBlank @Size(max = 100) String district,
            @Size(max = 20) String postalCode) {
    }

    /** Either savedAddressId (one of the customer's saved addresses) or a new address. */
    public record DeliveryInput(Long savedAddressId, @Valid AddressInput address, Long areaId,
            @NotNull LocalDate date, @Size(max = 500) String instructions) {
    }

    /**
     * cartRevision: the revision of the checkout draft the customer reviewed. expectedStandardSubtotal: the standard
     * items subtotal shown on the review page; when prices changed meanwhile the checkout is refused with 409
     * PRICE_CHANGED instead of charging a different amount.
     */
    public record CheckoutRequest(@NotNull Long cartRevision, @NotNull @Valid ContactInput customer,
            @NotNull @Valid RecipientInput recipient, @NotNull @Valid DeliveryInput delivery,
            @NotBlank @Size(max = 20) String paymentMethod,
            @Digits(integer = 10, fraction = 2) BigDecimal expectedStandardSubtotal,
            @AssertTrue(message = "must be accepted") boolean acceptPolicies) {
    }

    // ------------------------------------------------------------------ owner requests

    public record StatusChangeRequest(@NotBlank @Size(max = 40) String status, @Size(max = 1000) String note,
            Long version) {
    }

    public record NoteRequest(@NotBlank @Size(max = 2000) String note) {
    }

    public record CancelRequest(@NotBlank @Size(min = 3, max = 500) String reason, Long version) {
    }

    // ------------------------------------------------------------------ responses

    public record CustomizationView(String key, String label, String type, String value, String fileUrl,
            String fileName) {
    }

    public record ComponentView(String type, Long productId, Long variantId, String name, String variantLabel,
            int quantity, BigDecimal unitPrice, BigDecimal lineTotal, String details) {
    }

    public record ItemView(String itemReference, int lineNumber, String itemType, Long productId, Long variantId,
            String sku, String title, String productName, String variantLabel, String size, String color,
            String imageUrl, String pricingMode, int quantity, BigDecimal unitPrice, BigDecimal lineTotal,
            List<String> pendingCharges, String details, boolean designRequired,
            List<CustomizationView> customization, List<ComponentView> components) {
    }

    public record ContactView(String name, String phone, String email) {
    }

    public record RecipientView(boolean sameAsCustomer, String name, String phone, String giftMessage) {
    }

    /** dateKind: CONFIRMED when the shop confirmed the date, otherwise REQUESTED. */
    public record DeliveryView(String addressLine1, String addressLine2, String city, String district,
            String postalCode, String instructions, Long areaId, String areaName, BigDecimal deliveryCharge,
            LocalDate requestedDate, LocalDate confirmedDate, LocalDate date, String dateKind) {
    }

    public record StageView(String status, String label, boolean reached, boolean current) {
    }

    public record TimelineEntry(String fromStatus, String status, String label, String note, String actor,
            Instant at) {
    }

    /** Design approval state of one personalized item (Module 3 owns the design workflow). */
    public record DesignLink(String itemReference, String itemTitle, UUID designId, String status,
            int currentVersion, Integer approvedVersion) {
    }

    /** Customer-safe order details (C17, C10). */
    public record OrderView(String reference, String orderType, String status, String statusLabel,
            UUID checkoutId, Instant placedAt, Instant confirmedAt, Instant closedAt, String closedReason,
            ContactView customer, RecipientView recipient, DeliveryView delivery, String paymentMethod,
            BigDecimal itemsSubtotal, BigDecimal knownItemsSubtotal, BigDecimal deliveryCharge, BigDecimal total,
            String currency, boolean quotationRequired, String quotationReference, boolean designApprovalRequired,
            List<ItemView> items, List<StageView> progress, List<TimelineEntry> timeline, PaymentSummary payment,
            List<DesignLink> designs) {
    }

    public record NoteView(long id, String note, Instant createdAt) {
    }

    public record ReservedLineView(long variantId, int quantity, boolean tracked) {
    }

    /**
     * Owner-only panel (A04). quotation, costing and courier stay null until Modules 5, 7 Part B and 8 Part B provide
     * them: never invented here.
     */
    public record OwnerPanel(long customerId, List<String> allowedTransitions, boolean canCancel, long version,
            boolean stockReserved, boolean stockIssued, List<ReservedLineView> reservations, List<ProofView> proofs,
            List<NoteView> notes, Object quotation, Object costing, Object courier) {
    }

    public record OwnerOrderView(OrderView order, OwnerPanel owner) {
    }

    /** One row of My Orders (C17) and A03 Order Management. */
    public record OrderListItem(String reference, String orderType, String status, String statusLabel,
            Instant placedAt, String customerName, String itemSummary, String imageUrl, int itemCount,
            BigDecimal total, BigDecimal knownItemsSubtotal, boolean quotationRequired, LocalDate deliveryDate,
            String deliveryDateKind, String paymentStatus, String paymentMethod, boolean designApprovalRequired) {
    }

    public record CheckoutResult(UUID checkoutId, boolean replayed, OrderView standardOrder,
            OrderView customRequest) {
    }
}
