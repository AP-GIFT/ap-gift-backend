package com.apgift.catalog.product;

import com.apgift.catalog.category.Category;
import com.apgift.catalog.integration.StockAvailability;
import com.apgift.catalog.product.ProductDtos.AdminProduct;
import com.apgift.catalog.product.ProductDtos.AdminProductRow;
import com.apgift.catalog.product.ProductDtos.AdminVariant;
import com.apgift.catalog.product.ProductDtos.CategoryRef;
import com.apgift.catalog.product.ProductDtos.CustomizationFieldView;
import com.apgift.catalog.product.ProductDtos.ImageView;
import com.apgift.catalog.product.ProductDtos.ProductCard;
import com.apgift.catalog.product.ProductDtos.ProductDetail;
import com.apgift.catalog.product.ProductDtos.VariantView;
import com.apgift.common.files.FileStorageService;
import com.apgift.common.util.Money;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import org.springframework.stereotype.Component;

/** Builds catalog DTOs. Public mappings leave out inactive variants, stock quantities and internal fields. */
@Component
public class ProductMapper {

    private final AvailabilityResolver availability;

    public ProductMapper(AvailabilityResolver availability) {
        this.availability = availability;
    }

    public static CategoryRef ref(Category c) {
        return new CategoryRef(c.getId(), c.getSlug(), c.getName());
    }

    public static ImageView image(ProductImage i) {
        return new ImageView(i.getId(), i.getFilePublicId(), FileStorageService.urlOf(i.getFilePublicId()),
                i.getAltText(), i.getVariantId());
    }

    public static ImageView cover(Product p) {
        return p.getImages().isEmpty() ? null : image(p.getImages().getFirst());
    }

    public static List<CustomizationFieldView> fields(Product p) {
        return p.getCustomizationFields().stream()
                .map(f -> new CustomizationFieldView(f.getFieldKey(), f.getLabel(), f.getFieldType(), f.isRequired(),
                        f.getMaxLength(), f.getOptions(), f.getHelpText()))
                .toList();
    }

    public ProductCard card(Product p, Map<Long, StockAvailability> stock) {
        return new ProductCard(p.getId(), p.getSlug(), p.getName(), ref(p.getCategory()), p.getShortDescription(),
                p.getPricingMode(), p.getPriceFrom(), p.getPriceTo(), Money.CURRENCY, p.getFulfilmentType(),
                p.getPreparationDays(), p.isGiftBoxEligible(), p.isFeatured(), !p.getCustomizationFields().isEmpty(),
                cover(p), availability.productStatus(p, stock));
    }

    public ProductDetail detail(Product p, Map<Long, StockAvailability> stock) {
        List<ProductVariant> active = p.activeVariants();
        List<VariantView> variants = active.stream()
                .map(v -> new VariantView(v.getId(), v.getSku(), v.getSizeLabel(), v.getColorLabel(),
                        p.getPricingMode() == PricingMode.FIXED_PRICE ? v.getPrice() : null,
                        availability.variantStatus(p, v, stock)))
                .toList();
        List<String> sizes = active.stream().map(ProductVariant::getSizeLabel).filter(Objects::nonNull).distinct()
                .toList();
        List<String> colors = active.stream().map(ProductVariant::getColorLabel).filter(Objects::nonNull).distinct()
                .toList();
        List<ImageView> images = p.getImages().stream().map(ProductMapper::image).toList();
        return new ProductDetail(p.getId(), p.getSlug(), p.getName(), ref(p.getCategory()), p.getShortDescription(),
                p.getDescription(), p.getPricingMode(), p.getPriceFrom(), p.getPriceTo(), Money.CURRENCY,
                p.getFulfilmentType(), p.getPreparationDays(), p.isGiftBoxEligible(), new TreeSet<>(p.getOccasions()),
                images, variants, sizes, colors, fields(p), availability.productStatus(p, stock));
    }

    public AdminProductRow row(Product p, Map<Long, StockAvailability> stock) {
        return new AdminProductRow(p.getId(), p.getSlug(), p.getName(), variantSummary(p), ref(p.getCategory()),
                p.getPricingMode(), p.getPriceFrom(), p.getPriceTo(), p.getFulfilmentType(),
                !p.getCustomizationFields().isEmpty(), p.isGiftBoxEligible(), p.isFeatured(), p.getStatus(), cover(p),
                availability.productStock(p, stock), p.getUpdatedAt());
    }

    public AdminProduct admin(Product p, Map<Long, StockAvailability> stock) {
        List<AdminVariant> variants = p.getVariants().stream()
                .map(v -> new AdminVariant(v.getId(), v.getSku(), v.getSizeLabel(), v.getColorLabel(), v.getPrice(),
                        v.isActive(), v.getDisplayOrder(), availability.variantStock(p, v, stock)))
                .toList();
        return new AdminProduct(p.getId(), p.getSlug(), p.getName(), ref(p.getCategory()), p.getShortDescription(),
                p.getDescription(), p.getPricingMode(), p.getPriceFrom(), p.getPriceTo(), p.getFulfilmentType(),
                p.getPreparationDays(), p.isGiftBoxEligible(), p.isFeatured(), new TreeSet<>(p.getOccasions()),
                p.getStatus(), p.getArchivedAt(), p.getImages().stream().map(ProductMapper::image).toList(), variants,
                fields(p), availability.inventoryConnected(), p.getVersion(), p.getCreatedAt(), p.getUpdatedAt());
    }

    /** For example "3.5 feet · Pink / Cream" or "Standard". */
    static String variantSummary(Product p) {
        List<ProductVariant> active = p.activeVariants();
        List<String> sizes = active.stream().map(ProductVariant::getSizeLabel).filter(Objects::nonNull).distinct()
                .toList();
        List<String> colors = active.stream().map(ProductVariant::getColorLabel).filter(Objects::nonNull).distinct()
                .toList();
        String s = sizes.isEmpty() ? null : sizes.size() == 1 ? sizes.getFirst() : sizes.size() + " sizes";
        String c = colors.isEmpty() ? null : colors.size() <= 2 ? String.join(" / ", colors) : colors.size() + " colours";
        if (s == null && c == null) {
            return active.size() > 1 ? active.size() + " options" : "Standard";
        }
        return s == null ? c : c == null ? s : s + " · " + c;
    }
}
