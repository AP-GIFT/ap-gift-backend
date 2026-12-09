package com.apgift.catalog.product;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Request and response bodies for products. Public responses never contain stock quantities,
 * costs or inactive variants; quotation-required products always have null prices.
 */
public final class ProductDtos {

    private ProductDtos() {
    }

    /**
     * Availability shown to customers. IN_STOCK, LOW_STOCK, OUT_OF_STOCK and NOT_TRACKED come from
     * Module 6; MADE_TO_ORDER from the product's fulfilment type; UNKNOWN while inventory is not connected.
     */
    public enum AvailabilityStatus {
        IN_STOCK,
        LOW_STOCK,
        OUT_OF_STOCK,
        NOT_TRACKED,
        MADE_TO_ORDER,
        UNKNOWN
    }

    public record CategoryRef(Long id, String slug, String name) {
    }

    public record ImageView(Long id, UUID fileId, String url, String altText, Long variantId) {
    }

    /** Product card for listings, search results and the homepage. */
    public record ProductCard(Long id, String slug, String name, CategoryRef category, String shortDescription,
            PricingMode pricingMode, BigDecimal priceFrom, BigDecimal priceTo, String currency,
            FulfilmentType fulfilmentType, int preparationDays, boolean giftBoxEligible, boolean featured,
            boolean personalisable, ImageView image, AvailabilityStatus availability) {
    }

    public record VariantView(Long id, String sku, String size, String color, BigDecimal price,
            AvailabilityStatus availability) {
    }

    public record CustomizationFieldView(String key, String label, CustomizationFieldType type, boolean required,
            Integer maxLength, List<String> options, String helpText) {
    }

    /** Public product details. */
    public record ProductDetail(Long id, String slug, String name, CategoryRef category, String shortDescription,
            String description, PricingMode pricingMode, BigDecimal priceFrom, BigDecimal priceTo, String currency,
            FulfilmentType fulfilmentType, int preparationDays, boolean giftBoxEligible, Set<Occasion> occasions,
            List<ImageView> images, List<VariantView> variants, List<String> sizes, List<String> colors,
            List<CustomizationFieldView> customizationFields, AvailabilityStatus availability) {
    }

    /** Owner view of stock for one variant or product. quantity is null when Module 6 does not report it. */
    public record AdminStock(AvailabilityStatus status, Integer quantity) {
    }

    public record AdminProductRow(Long id, String slug, String name, String variantSummary, CategoryRef category,
            PricingMode pricingMode, BigDecimal priceFrom, BigDecimal priceTo, FulfilmentType fulfilmentType,
            boolean personalisable, boolean giftBoxEligible, boolean featured, ProductStatus status, ImageView image,
            AdminStock stock, Instant updatedAt) {
    }

    public record AdminVariant(Long id, String sku, String size, String color, BigDecimal price, boolean active,
            int displayOrder, AdminStock stock) {
    }

    public record AdminProduct(Long id, String slug, String name, CategoryRef category, String shortDescription,
            String description, PricingMode pricingMode, BigDecimal priceFrom, BigDecimal priceTo,
            FulfilmentType fulfilmentType, int preparationDays, boolean giftBoxEligible, boolean featured,
            Set<Occasion> occasions, ProductStatus status, Instant archivedAt, List<ImageView> images,
            List<AdminVariant> variants, List<CustomizationFieldView> customizationFields, boolean stockDataAvailable,
            long version, Instant createdAt, Instant updatedAt) {
    }

    public record VariantRequest(
            Long id,
            @Size(max = 40) String size,
            @Size(max = 40) String color,
            @DecimalMin("0.01") @DecimalMax("1000000.00") @Digits(integer = 7, fraction = 2) BigDecimal price,
            Boolean active) {
    }

    public record CustomizationFieldRequest(
            @NotBlank @Pattern(regexp = "[a-z][a-z0-9_]{0,39}",
                    message = "use lowercase letters, digits and underscores, starting with a letter") String key,
            @NotBlank @Size(max = 80) String label,
            @NotNull CustomizationFieldType type,
            boolean required,
            @Min(1) @Max(2000) Integer maxLength,
            @Size(max = 20) List<@NotBlank @Size(max = 60) String> options,
            @Size(max = 200) String helpText) {
    }

    /** Create (version ignored) or full update (version required). */
    public record ProductRequest(
            @NotNull Long categoryId,
            @NotBlank @Size(min = 2, max = 120) String name,
            @Size(max = 300) String shortDescription,
            @Size(max = 4000) String description,
            @NotNull PricingMode pricingMode,
            @NotNull FulfilmentType fulfilmentType,
            @Min(0) @Max(60) int preparationDays,
            boolean giftBoxEligible,
            boolean featured,
            Set<Occasion> occasions,
            @NotEmpty @Size(max = 50) List<@Valid @NotNull VariantRequest> variants,
            @Size(max = 20) List<@Valid @NotNull CustomizationFieldRequest> customizationFields,
            Long version) {
    }

    /** Filter options that exist in the public catalog (optionally within one category). */
    public record CatalogFacets(List<String> sizes, List<String> colors, BigDecimal minPrice, BigDecimal maxPrice) {
    }

    public record StatusRequest(@NotNull ProductStatus status) {
    }

    public record ImageOrderRequest(@NotEmpty @Size(max = 20) List<@NotNull Long> imageIds) {
    }
}
