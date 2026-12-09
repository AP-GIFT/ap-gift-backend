package com.apgift.catalog.product;

import com.apgift.catalog.category.Category;
import com.apgift.common.audit.AuditableEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** A catalog product (table "products"). Holds product information and selling prices only, never stock or cost. */
@Entity
@Table(name = "products")
public class Product extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 140, updatable = false)
    private String slug;

    @Column(name = "short_description", length = 300)
    private String shortDescription;

    @Column(length = 4000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "pricing_mode", nullable = false, length = 20)
    private PricingMode pricingMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "fulfilment_type", nullable = false, length = 20)
    private FulfilmentType fulfilmentType;

    @Column(name = "preparation_days", nullable = false)
    private int preparationDays;

    @Column(name = "gift_box_eligible", nullable = false)
    private boolean giftBoxEligible;

    @Column(nullable = false)
    private boolean featured;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ProductStatus status = ProductStatus.INACTIVE;

    @Column(name = "price_from", precision = 12, scale = 2)
    private BigDecimal priceFrom;

    @Column(name = "price_to", precision = 12, scale = 2)
    private BigDecimal priceTo;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @org.hibernate.annotations.BatchSize(size = 50)
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "product_occasions", joinColumns = @JoinColumn(name = "product_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "occasion", length = 20)
    private Set<Occasion> occasions = EnumSet.noneOf(Occasion.class);

    @org.hibernate.annotations.BatchSize(size = 50)
    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL)
    @OrderBy("displayOrder asc, id asc")
    private List<ProductVariant> variants = new ArrayList<>();

    @org.hibernate.annotations.BatchSize(size = 50)
    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("displayOrder asc, id asc")
    private List<ProductImage> images = new ArrayList<>();

    @org.hibernate.annotations.BatchSize(size = 50)
    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("displayOrder asc, id asc")
    private List<CustomizationFieldDef> customizationFields = new ArrayList<>();

    protected Product() {
    }

    public Product(String slug) {
        this.slug = slug;
    }

    void updateDetails(Category category, String name, String shortDescription, String description,
            PricingMode pricingMode, FulfilmentType fulfilmentType, int preparationDays, boolean giftBoxEligible,
            boolean featured, Set<Occasion> occasions) {
        this.category = category;
        this.name = name;
        this.shortDescription = shortDescription;
        this.description = description;
        this.pricingMode = pricingMode;
        this.fulfilmentType = fulfilmentType;
        this.preparationDays = preparationDays;
        this.giftBoxEligible = giftBoxEligible;
        this.featured = featured;
        this.occasions.clear();
        this.occasions.addAll(occasions);
    }

    void changeStatus(ProductStatus newStatus, Instant now) {
        this.status = newStatus;
        this.archivedAt = newStatus == ProductStatus.ARCHIVED ? now : null;
    }

    /** Recomputes the denormalised price range from the active variants (null for quotation products). */
    void refreshPriceRange() {
        if (pricingMode == PricingMode.QUOTATION_REQUIRED) {
            priceFrom = null;
            priceTo = null;
            return;
        }
        List<BigDecimal> prices = activeVariants().stream().map(ProductVariant::getPrice).filter(Objects::nonNull)
                .toList();
        priceFrom = prices.stream().min(Comparator.naturalOrder()).orElse(null);
        priceTo = prices.stream().max(Comparator.naturalOrder()).orElse(null);
    }

    public List<ProductVariant> activeVariants() {
        return variants.stream().filter(ProductVariant::isActive).toList();
    }

    public boolean isPublic() {
        return status == ProductStatus.ACTIVE && category.isActive();
    }

    public Long getId() {
        return id;
    }

    public Category getCategory() {
        return category;
    }

    public String getName() {
        return name;
    }

    public String getSlug() {
        return slug;
    }

    public String getShortDescription() {
        return shortDescription;
    }

    public String getDescription() {
        return description;
    }

    public PricingMode getPricingMode() {
        return pricingMode;
    }

    public FulfilmentType getFulfilmentType() {
        return fulfilmentType;
    }

    public int getPreparationDays() {
        return preparationDays;
    }

    public boolean isGiftBoxEligible() {
        return giftBoxEligible;
    }

    public boolean isFeatured() {
        return featured;
    }

    public ProductStatus getStatus() {
        return status;
    }

    public BigDecimal getPriceFrom() {
        return priceFrom;
    }

    public BigDecimal getPriceTo() {
        return priceTo;
    }

    public Instant getArchivedAt() {
        return archivedAt;
    }

    public Set<Occasion> getOccasions() {
        return occasions;
    }

    public List<ProductVariant> getVariants() {
        return variants;
    }

    public List<ProductImage> getImages() {
        return images;
    }

    public List<CustomizationFieldDef> getCustomizationFields() {
        return customizationFields;
    }
}
