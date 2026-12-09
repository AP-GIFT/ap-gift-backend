package com.apgift.catalog.product;

import com.apgift.catalog.CatalogUploads;
import com.apgift.catalog.Slugs;
import com.apgift.catalog.category.Category;
import com.apgift.catalog.category.CategoryService;
import com.apgift.catalog.integration.StockAvailability;
import com.apgift.catalog.product.ProductDtos.AdminProduct;
import com.apgift.catalog.product.ProductDtos.AdminProductRow;
import com.apgift.catalog.product.ProductDtos.CustomizationFieldRequest;
import com.apgift.catalog.product.ProductDtos.ProductRequest;
import com.apgift.catalog.product.ProductDtos.VariantRequest;
import com.apgift.catalog.product.ProductSearch.SortOrder;
import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.files.FileStorageService;
import com.apgift.common.files.StoredFile;
import com.apgift.common.response.PageResponse;
import com.apgift.common.util.Money;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Owner product administration. Products and variants are never deleted: products are archived and
 * variants deactivated, so carts, orders and stock records that refer to them stay valid.
 */
@Service
public class ProductAdminService {

    private static final int MAX_ADMIN_PAGE_SIZE = 100;

    private final ProductRepository products;
    private final ProductVariantRepository variants;
    private final CategoryService categories;
    private final ProductMapper mapper;
    private final AvailabilityResolver availability;
    private final FileStorageService files;
    private final AuditLogService auditLog;
    private final Clock clock;

    public ProductAdminService(ProductRepository products, ProductVariantRepository variants,
            CategoryService categories, ProductMapper mapper, AvailabilityResolver availability,
            FileStorageService files, AuditLogService auditLog, Clock clock) {
        this.products = products;
        this.variants = variants;
        this.categories = categories;
        this.mapper = mapper;
        this.availability = availability;
        this.files = files;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminProductRow> list(ProductSearch search, SortOrder sort, int page, int size) {
        Page<Product> result = products.findAll(search.toSpecification(),
                PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_ADMIN_PAGE_SIZE), sort.toSort()));
        Map<Long, StockAvailability> stock = availability.lookup(result.getContent());
        return PageResponse.from(result, p -> mapper.row(p, stock));
    }

    @Transactional(readOnly = true)
    public AdminProduct get(long id) {
        Product p = load(id);
        return mapper.admin(p, availability.lookup(List.of(p)));
    }

    /** Creates an INACTIVE product; the owner activates it once it is ready. */
    @Transactional
    public AdminProduct create(ProductRequest r) {
        validate(r);
        Category category = categories.load(r.categoryId());
        Product p = new Product(Slugs.unique(r.name(), 140, products::existsBySlug));
        applyDetails(p, category, r);
        p = products.saveAndFlush(p);
        applyVariants(p, r);
        applyFields(p, r.customizationFields());
        p.refreshPriceRange();
        p = products.saveAndFlush(p);
        auditLog.record("PRODUCT_CREATED", "product", p.getId(), Map.of("name", p.getName()));
        return mapper.admin(p, availability.lookup(List.of(p)));
    }

    /** Full update of details, variants and customization fields (the request replaces the current values). */
    @Transactional
    public AdminProduct update(long id, ProductRequest r) {
        Product p = load(id);
        if (r.version() == null || r.version() != p.getVersion()) {
            throw staleData();
        }
        if (p.getStatus() == ProductStatus.ARCHIVED) {
            throw new BusinessRuleException("PRODUCT_ARCHIVED", "Restore the product before editing it.");
        }
        validate(r);
        Category category = categories.load(r.categoryId());
        applyDetails(p, category, r);
        applyVariants(p, r);
        applyFields(p, r.customizationFields());
        p.refreshPriceRange();
        if (p.getStatus() == ProductStatus.ACTIVE) {
            requireSellable(p);
        }
        p = products.saveAndFlush(p);
        auditLog.record("PRODUCT_UPDATED", "product", id, Map.of("name", p.getName()));
        return mapper.admin(p, availability.lookup(List.of(p)));
    }

    /** ACTIVE, INACTIVE or ARCHIVED (archive replaces deletion). */
    @Transactional
    public AdminProduct changeStatus(long id, ProductStatus status) {
        Product p = load(id);
        if (p.getStatus() == status) {
            return mapper.admin(p, availability.lookup(List.of(p)));
        }
        if (status == ProductStatus.ACTIVE) {
            if (p.getStatus() == ProductStatus.ARCHIVED) {
                throw new BusinessRuleException("PRODUCT_ARCHIVED",
                        "Archived products must be restored to inactive before they are activated again.");
            }
            requireSellable(p);
            if (!p.getCategory().isActive()) {
                throw new BusinessRuleException("CATEGORY_INACTIVE", "Activate the product's category first.");
            }
        }
        ProductStatus previous = p.getStatus();
        p.changeStatus(status, Instant.now(clock));
        p = products.saveAndFlush(p);
        auditLog.record("PRODUCT_STATUS_CHANGED", "product", id, Map.of("from", previous, "to", status));
        return mapper.admin(p, availability.lookup(List.of(p)));
    }

    @Transactional
    public AdminProduct addImage(long id, MultipartFile upload, String altText, Long variantId, long ownerId) {
        Product p = load(id);
        if (p.getImages().size() >= CatalogUploads.MAX_IMAGES_PER_PRODUCT) {
            throw new BusinessRuleException("TOO_MANY_IMAGES",
                    "A product can have at most " + CatalogUploads.MAX_IMAGES_PER_PRODUCT + " images.");
        }
        if (variantId != null && p.getVariants().stream().noneMatch(v -> v.getId().equals(variantId))) {
            throw new BusinessRuleException("VARIANT_NOT_FOUND", "That option does not belong to this product.");
        }
        String alt = altText == null || altText.isBlank() ? p.getName() : altText.trim();
        if (alt.length() > 150) {
            throw new BusinessRuleException("ALT_TEXT_TOO_LONG", "Image description must be 150 characters or less.");
        }
        StoredFile stored = files.store(upload, CatalogUploads.PRODUCT_IMAGE, ownerId);
        int order = p.getImages().stream().mapToInt(ProductImage::getDisplayOrder).max().orElse(-1) + 1;
        p.getImages().add(new ProductImage(p, stored.getId(), stored.getPublicId(), variantId, alt, order,
                Instant.now(clock)));
        p = products.saveAndFlush(p);
        auditLog.record("PRODUCT_IMAGE_ADDED", "product", id, Map.of("file", stored.getPublicId()));
        return mapper.admin(p, availability.lookup(List.of(p)));
    }

    @Transactional
    public AdminProduct removeImage(long id, long imageId) {
        Product p = load(id);
        ProductImage image = p.getImages().stream().filter(i -> i.getId().equals(imageId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND", "Image not found."));
        p.getImages().remove(image);
        p = products.saveAndFlush(p);
        files.findActive(image.getStoredFileId()).ifPresent(files::delete);
        auditLog.record("PRODUCT_IMAGE_REMOVED", "product", id, Map.of("file", image.getFilePublicId()));
        return mapper.admin(p, availability.lookup(List.of(p)));
    }

    /** Sets the image order; the first image becomes the cover. The list must name every image once. */
    @Transactional
    public AdminProduct reorderImages(long id, List<Long> imageIds) {
        Product p = load(id);
        Set<Long> current = new HashSet<>(p.getImages().stream().map(ProductImage::getId).toList());
        if (imageIds.size() != current.size() || !current.equals(new HashSet<>(imageIds))) {
            throw new BusinessRuleException("IMAGE_ORDER_INVALID", "List every image of the product exactly once.");
        }
        for (ProductImage image : p.getImages()) {
            image.setDisplayOrder(imageIds.indexOf(image.getId()));
        }
        p.getImages().sort((a, b) -> Integer.compare(a.getDisplayOrder(), b.getDisplayOrder()));
        p = products.saveAndFlush(p);
        auditLog.record("PRODUCT_IMAGES_REORDERED", "product", id, null);
        return mapper.admin(p, availability.lookup(List.of(p)));
    }

    public Product load(long id) {
        return products.findById(id).orElseThrow(ProductService::notFound);
    }

    // ---------- rules ----------

    private static void validate(ProductRequest r) {
        boolean fixed = r.pricingMode() == PricingMode.FIXED_PRICE;
        List<VariantRequest> active = r.variants().stream().filter(v -> v.active() == null || v.active()).toList();
        if (active.isEmpty()) {
            throw new BusinessRuleException("VARIANT_REQUIRED", "Keep at least one active option.");
        }
        for (VariantRequest v : r.variants()) {
            boolean isActive = v.active() == null || v.active();
            if (fixed && isActive && v.price() == null) {
                throw new BusinessRuleException("PRICE_REQUIRED", "Enter a selling price for every active option.");
            }
            if (!fixed && v.price() != null) {
                throw new BusinessRuleException("PRICE_NOT_ALLOWED",
                        "Quotation-required products cannot have fixed prices. Leave the prices empty.");
            }
        }
        Set<String> options = new HashSet<>();
        for (VariantRequest v : r.variants()) {
            if (!options.add(optionKey(v.size(), v.color()))) {
                throw new BusinessRuleException("DUPLICATE_VARIANT", "Two options have the same size and colour.");
            }
        }
        if (r.giftBoxEligible() && !fixed) {
            throw new BusinessRuleException("GIFT_BOX_REQUIRES_FIXED_PRICE",
                    "Only fixed-price products can be offered in gift boxes.");
        }
        List<CustomizationFieldRequest> fields = r.customizationFields() == null ? List.of() : r.customizationFields();
        Set<String> keys = new HashSet<>();
        for (CustomizationFieldRequest f : fields) {
            if (!keys.add(f.key())) {
                throw new BusinessRuleException("DUPLICATE_FIELD_KEY", "Two personalisation fields use the key " + f.key() + ".");
            }
            boolean select = f.type() == CustomizationFieldType.SELECT;
            int optionCount = f.options() == null ? 0 : f.options().size();
            if (select && optionCount < 2) {
                throw new BusinessRuleException("FIELD_OPTIONS_REQUIRED", "A choice field needs at least two options.");
            }
            if (!select && optionCount > 0) {
                throw new BusinessRuleException("FIELD_OPTIONS_NOT_ALLOWED", "Only choice fields can have options.");
            }
            if (f.maxLength() != null && f.type() != CustomizationFieldType.TEXT
                    && f.type() != CustomizationFieldType.LONG_TEXT) {
                throw new BusinessRuleException("FIELD_MAX_LENGTH_NOT_ALLOWED",
                        "Maximum length applies only to text fields.");
            }
        }
    }

    private static void requireSellable(Product p) {
        if (p.activeVariants().isEmpty()) {
            throw new BusinessRuleException("VARIANT_REQUIRED", "Keep at least one active option.");
        }
        if (p.getPricingMode() == PricingMode.FIXED_PRICE
                && p.activeVariants().stream().anyMatch(v -> v.getPrice() == null)) {
            throw new BusinessRuleException("PRICE_REQUIRED", "Enter a selling price for every active option.");
        }
    }

    private static void applyDetails(Product p, Category category, ProductRequest r) {
        Set<Occasion> occasions = r.occasions() == null || r.occasions().isEmpty() ? EnumSet.noneOf(Occasion.class)
                : EnumSet.copyOf(r.occasions());
        p.updateDetails(category, r.name().trim(), trim(r.shortDescription()), trim(r.description()),
                r.pricingMode(), r.fulfilmentType(), r.preparationDays(), r.giftBoxEligible(), r.featured(),
                occasions);
    }

    /**
     * Updates variants by id, adds new ones (re-activating a deactivated variant with the same options),
     * and deactivates variants missing from the request.
     */
    private void applyVariants(Product p, ProductRequest r) {
        boolean fixed = r.pricingMode() == PricingMode.FIXED_PRICE;
        Map<Long, ProductVariant> byId = new HashMap<>();
        Map<String, ProductVariant> byOption = new HashMap<>();
        for (ProductVariant v : p.getVariants()) {
            byId.put(v.getId(), v);
            byOption.put(optionKey(v.getSizeLabel(), v.getColorLabel()), v);
        }
        Map<ProductVariant, VariantRequest> kept = new LinkedHashMap<>();
        List<VariantRequest> added = new ArrayList<>();
        for (VariantRequest v : r.variants()) {
            if (v.id() != null) {
                ProductVariant existing = byId.get(v.id());
                if (existing == null) {
                    throw new BusinessRuleException("VARIANT_NOT_FOUND", "An option does not belong to this product.");
                }
                kept.put(existing, v);
            } else {
                ProductVariant same = byOption.get(optionKey(v.size(), v.color()));
                if (same != null && !kept.containsKey(same)) {
                    kept.put(same, v);
                } else {
                    added.add(v);
                }
            }
        }
        for (ProductVariant v : p.getVariants()) {
            if (!kept.containsKey(v)) {
                v.deactivate();
                if (!fixed) {
                    v.update(v.getSizeLabel(), v.getColorLabel(), null, false, v.getDisplayOrder());
                }
            }
        }
        int order = 0;
        for (VariantRequest v : r.variants()) {
            ProductVariant target = kept.entrySet().stream().filter(e -> e.getValue() == v).map(Map.Entry::getKey)
                    .findFirst().orElse(null);
            if (target == null) {
                target = new ProductVariant(p, nextSku(p));
                p.getVariants().add(target);
            }
            target.update(trim(v.size()), trim(v.color()), fixed ? Money.of(v.price()) : null,
                    v.active() == null || v.active(), order++);
        }
    }

    private String nextSku(Product p) {
        int n = p.getVariants().size() + 1;
        String sku = "APG-%d-%02d".formatted(p.getId(), n);
        while (variants.existsBySku(sku) || skuInMemory(p, sku)) {
            sku = "APG-%d-%02d".formatted(p.getId(), ++n);
        }
        return sku;
    }

    private static boolean skuInMemory(Product p, String sku) {
        return p.getVariants().stream().anyMatch(v -> sku.equals(v.getSku()));
    }

    private static void applyFields(Product p, List<CustomizationFieldRequest> requested) {
        List<CustomizationFieldRequest> fields = requested == null ? List.of() : requested;
        Map<String, CustomizationFieldDef> existing = new HashMap<>();
        p.getCustomizationFields().forEach(f -> existing.put(f.getFieldKey(), f));
        Set<String> keys = new HashSet<>(fields.stream().map(CustomizationFieldRequest::key).toList());
        p.getCustomizationFields().removeIf(f -> !keys.contains(f.getFieldKey()));
        int order = 0;
        for (CustomizationFieldRequest f : fields) {
            CustomizationFieldDef def = existing.get(f.key());
            if (def == null) {
                def = new CustomizationFieldDef(p, f.key());
                p.getCustomizationFields().add(def);
            }
            def.update(f.label().trim(), f.type(), f.required(), f.maxLength(),
                    f.options() == null ? null : f.options().stream().map(String::trim).toList(),
                    trim(f.helpText()), order++);
        }
        p.getCustomizationFields().sort((a, b) -> Integer.compare(a.getDisplayOrder(), b.getDisplayOrder()));
    }

    private static String optionKey(String size, String color) {
        return norm(size) + "|" + norm(color);
    }

    private static String norm(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static ApiException staleData() {
        return new ConflictException("STALE_DATA", "This record was changed by someone else. Reload and try again.");
    }
}
