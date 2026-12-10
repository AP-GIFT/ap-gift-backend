package com.apgift.catalog.api;

import com.apgift.catalog.category.CategoryRepository;
import com.apgift.catalog.product.CustomizationFieldType;
import com.apgift.catalog.product.FulfilmentType;
import com.apgift.catalog.product.PricingMode;
import com.apgift.catalog.product.Product;
import com.apgift.catalog.product.ProductMapper;
import com.apgift.catalog.product.ProductRepository;
import com.apgift.catalog.product.ProductStatus;
import com.apgift.catalog.product.ProductVariant;
import com.apgift.catalog.product.ProductVariantRepository;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.util.Money;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Public Java API of the catalog for other modules (Members 3, 4, 5 and 6). Use this instead of the
 * catalog repositories or tables. All methods are read-only and return immutable snapshots.
 *
 * <ul>
 *   <li>Member 3 (cart, gift boxes, personalization): {@link #requireSellableVariant}, {@link #findProduct}
 *       for customization fields and gift box eligibility.</li>
 *   <li>Member 4 (orders): {@link #requireSellableVariant} at checkout; copy {@code unitPrice} into the order
 *       snapshot. Later price changes never alter historical orders.</li>
 *   <li>Member 5 (quotations): {@link #findVariant} for QUOTATION_REQUIRED items (unitPrice is always null).</li>
 *   <li>Member 6 (inventory): {@link #findVariants} and {@link #findStockTrackableVariants} to label stock items; stock itself stays in Module 6.</li>
 * </ul>
 */
@Service
public class CatalogLookupService {

    private final ProductRepository products;
    private final ProductVariantRepository variants;
    private final CategoryRepository categories;

    public CatalogLookupService(ProductRepository products, ProductVariantRepository variants,
            CategoryRepository categories) {
        this.products = products;
        this.variants = variants;
        this.categories = categories;
    }

    /** A category by id (Member 3 special sourcing and bulk inquiries). */
    public record CategorySnapshot(Long id, String slug, String name, boolean active) {
    }

    @Transactional(readOnly = true)
    public Optional<CategorySnapshot> findCategory(long categoryId) {
        return categories.findById(categoryId)
                .map(c -> new CategorySnapshot(c.getId(), c.getSlug(), c.getName(), c.isActive()));
    }

    /**
     * One variant with its current selling price.
     *
     * @param sellable  product is ACTIVE, its category is active and the variant is active
     * @param unitPrice current selling price in LKR; null for QUOTATION_REQUIRED products
     */
    public record VariantSnapshot(Long productId, Long variantId, String sku, String productName, String productSlug,
            String variantLabel, String size, String color, Long categoryId, String categoryName,
            PricingMode pricingMode, BigDecimal unitPrice, String currency, FulfilmentType fulfilmentType,
            int preparationDays, boolean giftBoxEligible, boolean personalisationRequired, boolean sellable,
            String imageUrl) {
    }

    public record CustomizationFieldSnapshot(String key, String label, CustomizationFieldType type, boolean required,
            Integer maxLength, List<String> options) {
    }

    public record ProductSnapshot(Long productId, String slug, String name, Long categoryId, String categoryName,
            PricingMode pricingMode, FulfilmentType fulfilmentType, int preparationDays, boolean giftBoxEligible,
            ProductStatus status, boolean publiclyVisible, List<VariantSnapshot> variants,
            List<CustomizationFieldSnapshot> customizationFields) {
    }

    @Transactional(readOnly = true)
    public Optional<VariantSnapshot> findVariant(long variantId) {
        return variants.findById(variantId).map(CatalogLookupService::snapshot);
    }

    @Transactional(readOnly = true)
    public List<VariantSnapshot> findVariants(Collection<Long> variantIds) {
        return variantIds.isEmpty() ? List.of()
                : variants.findByIdIn(variantIds).stream().map(CatalogLookupService::snapshot).toList();
    }

    /**
     * Variants of STOCKED products that are not archived (for Module 6 inventory lists). Read-only; stock itself
     * stays in Module 6.
     */
    @Transactional(readOnly = true)
    public List<VariantSnapshot> findStockTrackableVariants() {
        return variants.findStockTrackableVariants().stream().map(CatalogLookupService::snapshot).toList();
    }

    /** The variant if it can be bought now; otherwise 422 PRODUCT_NOT_AVAILABLE. */
    @Transactional(readOnly = true)
    public VariantSnapshot requireSellableVariant(long variantId) {
        return findVariant(variantId).filter(VariantSnapshot::sellable).orElseThrow(
                () -> new BusinessRuleException("PRODUCT_NOT_AVAILABLE", "This product is no longer available."));
    }

    /** Category name per product id, for reports (one query; unknown ids are left out). */
    @Transactional(readOnly = true)
    public java.util.Map<Long, String> categoryNames(Collection<Long> productIds) {
        java.util.Map<Long, String> result = new java.util.HashMap<>();
        if (productIds == null || productIds.isEmpty()) {
            return result;
        }
        products.findAllById(productIds).forEach(p -> result.put(p.getId(), p.getCategory().getName()));
        return result;
    }

    /** Product with all variants (inactive included, marked not sellable) and its customization fields. */
    @Transactional(readOnly = true)
    public Optional<ProductSnapshot> findProduct(long productId) {
        return products.findById(productId).map(p -> new ProductSnapshot(p.getId(), p.getSlug(), p.getName(),
                p.getCategory().getId(), p.getCategory().getName(), p.getPricingMode(), p.getFulfilmentType(),
                p.getPreparationDays(), p.isGiftBoxEligible(), p.getStatus(), p.isPublic(),
                p.getVariants().stream().map(CatalogLookupService::snapshot).toList(),
                p.getCustomizationFields().stream().map(f -> new CustomizationFieldSnapshot(f.getFieldKey(),
                        f.getLabel(), f.getFieldType(), f.isRequired(), f.getMaxLength(), f.getOptions())).toList()));
    }

    private static VariantSnapshot snapshot(ProductVariant v) {
        Product p = v.getProduct();
        var cover = ProductMapper.cover(p);
        return new VariantSnapshot(p.getId(), v.getId(), v.getSku(), p.getName(), p.getSlug(), v.label(),
                v.getSizeLabel(), v.getColorLabel(), p.getCategory().getId(), p.getCategory().getName(),
                p.getPricingMode(), p.getPricingMode() == PricingMode.FIXED_PRICE ? v.getPrice() : null,
                Money.CURRENCY, p.getFulfilmentType(), p.getPreparationDays(), p.isGiftBoxEligible(),
                p.getCustomizationFields().stream().anyMatch(f -> f.isRequired()),
                p.isPublic() && v.isActive() && p.getStatus() == ProductStatus.ACTIVE,
                cover == null ? null : cover.url());
    }
}
