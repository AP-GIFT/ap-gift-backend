package com.apgift.personalization.cart;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Request and response bodies of the cart, gift box and special request API. Money is a JSON string. */
public final class CartDtos {

    private CartDtos() {
    }

    // ----- requests

    /** customization: field key to value; IMAGE_UPLOAD values are cart upload ids. */
    public record AddItemRequest(@NotNull Long variantId, @NotNull @Min(1) @Max(1000) Integer quantity,
            @Size(max = 20) Map<String, String> customization) {
    }

    /** Any field may be omitted. Sending customization replaces all values; an empty map removes them. */
    public record UpdateItemRequest(@Min(1) @Max(1000) Integer quantity, Long variantId,
            @Size(max = 20) Map<String, String> customization) {
    }

    public record BoxItemRequest(@NotNull Long variantId, @NotNull @Min(1) @Max(1000) Integer quantity) {
    }

    public record QuantityRequest(@NotNull @Min(1) @Max(1000) Integer quantity) {
    }

    public record BoxPersonalizationRequest(@Size(max = 40) String occasion, @Size(max = 40) String relationship,
            @Size(max = 80) String recipientName, @Size(max = 40) String boxStyle, @Size(max = 40) String boxColour,
            @Size(max = 40) String wrappingStyle, @Size(max = 250) String giftMessage,
            @Size(max = 1000) String instructions, UUID referenceImageId) {
    }

    /** giftBoxId: add the request inside that gift box; omit for a standalone cart request. */
    public record SpecialRequestRequest(Long giftBoxId, @NotBlank @Size(max = 120) String itemName,
            @NotNull Long categoryId, @NotNull @Min(1) @Max(1000) Integer quantity,
            @Size(max = 200) String preferences, @NotBlank @Size(min = 10, max = 1000) String description,
            @Positive @Digits(integer = 10, fraction = 2) BigDecimal budget, @Size(max = 1000) String notes,
            UUID referenceImageId) {
    }

    // ----- responses

    public record FileRef(UUID id, String fileName, String contentType, long sizeBytes, String url) {
    }

    /** A cart line problem. Blocking issues must be fixed before checkout. */
    public record Issue(String code, String message, boolean blocking) {
    }

    public record CustomizationValue(String key, String label, String type, String value, FileRef file) {
    }

    /**
     * A catalog product line. unitPrice and lineTotal are null when the price is quotation-required (never zero).
     */
    public record ProductLine(Long itemId, Long productId, String productSlug, String productName, Long variantId,
            String variantLabel, String size, String color, String sku, String imageUrl, String pricingMode,
            int quantity, int maxQuantity, BigDecimal unitPrice, BigDecimal lineTotal, BigDecimal addedUnitPrice,
            boolean priceChanged, String availability, List<CustomizationValue> customization, List<Issue> issues) {
    }

    public record SpecialRequestView(Long itemId, Long giftBoxId, String itemName, Long categoryId,
            String categoryName, int quantity, String preferences, String description, BigDecimal budget,
            String notes, FileRef referenceImage, String status) {
    }

    public record BoxPersonalization(String occasion, String relationship, String recipientName, String boxStyle,
            String boxColour, String wrappingStyle, String giftMessage, String instructions,
            FileRef referenceImage) {
    }

    public record GiftBoxView(Long itemId, String state, List<ProductLine> items,
            List<SpecialRequestView> specialItems, BoxPersonalization personalization, int unitCount, int maxUnits,
            BigDecimal knownSubtotal, List<String> pendingCharges, List<Issue> issues, boolean readyForCart) {
    }

    /**
     * A custom request group entry (customized or quotation-required product, gift box or special request).
     * knownSubtotal covers only known item prices; pendingCharges lists what the owner still has to quote.
     */
    public record CustomRequestView(Long itemId, String type, String title, ProductLine product,
            GiftBoxView giftBox, SpecialRequestView specialRequest, BigDecimal knownSubtotal,
            List<String> pendingCharges, List<Issue> issues) {
    }

    /**
     * Known totals only. knownStandardTotal excludes delivery (calculated at checkout). Custom requests never
     * produce a total: quotationRequired tells the client to show "Quotation required" instead.
     */
    public record CartSummary(int standardItemCount, BigDecimal standardSubtotal, BigDecimal knownStandardTotal,
            int customRequestCount, BigDecimal customKnownSubtotal, boolean quotationRequired,
            List<String> pendingCharges, String deliveryCharge, int blockingIssueCount, boolean checkoutReady,
            String currency) {
    }

    public record Notice(String code, String message) {
    }

    public record CartView(UUID cartId, boolean guest, long revision, int itemCount, List<ProductLine> standardItems,
            List<CustomRequestView> customRequests, CartSummary summary, List<Notice> notices, Instant updatedAt) {
    }

    public record GiftBoxOptions(List<String> occasions, List<String> relationships, List<String> boxStyles,
            List<String> boxColours, List<String> wrappingStyles, int maxUnits, int maxLineQuantity,
            int maxSpecialItems, int giftMessageMaxLength) {
    }
}
