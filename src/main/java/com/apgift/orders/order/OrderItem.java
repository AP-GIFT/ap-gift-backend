package com.apgift.orders.order;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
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
import java.util.ArrayList;
import java.util.List;

/** Immutable snapshot of one ordered line. Prices are copied at checkout and never recalculated. */
@Entity
@Table(name = "order_items")
public class OrderItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private CustomerOrder order;

    @Column(name = "line_number", nullable = false, updatable = false)
    private int lineNumber;
    @Column(name = "item_reference", nullable = false, updatable = false, length = 60)
    private String itemReference;
    @Enumerated(EnumType.STRING)
    @Column(name = "item_type", nullable = false, updatable = false, length = 30)
    private OrderItemType itemType;
    @Column(name = "cart_item_id", updatable = false)
    private Long cartItemId;
    @Column(name = "product_id", updatable = false)
    private Long productId;
    @Column(name = "variant_id", updatable = false)
    private Long variantId;
    @Column(updatable = false, length = 40)
    private String sku;
    @Column(nullable = false, updatable = false, length = 200)
    private String title;
    @Column(name = "product_name", updatable = false, length = 160)
    private String productName;
    @Column(name = "variant_label", updatable = false, length = 120)
    private String variantLabel;
    @Column(updatable = false, length = 60)
    private String size;
    @Column(updatable = false, length = 60)
    private String color;
    @Column(name = "category_name", updatable = false, length = 120)
    private String categoryName;
    @Column(name = "image_url", updatable = false, length = 500)
    private String imageUrl;
    @Column(name = "pricing_mode", updatable = false, length = 30)
    private String pricingMode;
    @Column(nullable = false, updatable = false)
    private int quantity;
    @Column(name = "unit_price", precision = 12, scale = 2, updatable = false)
    private BigDecimal unitPrice;
    @Column(name = "line_total", precision = 12, scale = 2, updatable = false)
    private BigDecimal lineTotal;
    @Column(name = "pending_charges", updatable = false, length = 1000)
    private String pendingCharges;
    @Column(updatable = false, length = 4000)
    private String details;
    @Column(name = "design_required", nullable = false, updatable = false)
    private boolean designRequired;

    @OneToMany(mappedBy = "item", cascade = CascadeType.ALL)
    @OrderBy("position")
    private List<OrderItemComponent> components = new ArrayList<>();

    @OneToMany(mappedBy = "item", cascade = CascadeType.ALL)
    @OrderBy("position")
    private List<OrderItemCustomization> customizations = new ArrayList<>();

    protected OrderItem() {
    }

    public OrderItem(int lineNumber, String itemReference, OrderItemType itemType, Long cartItemId, String title,
            int quantity, BigDecimal unitPrice, BigDecimal lineTotal) {
        this.lineNumber = lineNumber;
        this.itemReference = itemReference;
        this.itemType = itemType;
        this.cartItemId = cartItemId;
        this.title = title;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.lineTotal = lineTotal;
    }

    public OrderItem product(Long productId, Long variantId, String sku, String productName, String variantLabel,
            String size, String color, String categoryName, String imageUrl, String pricingMode) {
        this.productId = productId;
        this.variantId = variantId;
        this.sku = sku;
        this.productName = productName;
        this.variantLabel = variantLabel;
        this.size = size;
        this.color = color;
        this.categoryName = categoryName;
        this.imageUrl = imageUrl;
        this.pricingMode = pricingMode;
        return this;
    }

    public OrderItem notes(String pendingCharges, String details, boolean designRequired) {
        this.pendingCharges = pendingCharges;
        this.details = details;
        this.designRequired = designRequired;
        return this;
    }

    public void addComponent(OrderItemComponent component) {
        component.attachTo(this, components.size() + 1);
        components.add(component);
    }

    public void addCustomization(OrderItemCustomization customization) {
        customization.attachTo(this, customizations.size() + 1);
        customizations.add(customization);
    }

    void attachTo(CustomerOrder order) {
        this.order = order;
    }

    public Long getId() { return id; }
    public CustomerOrder getOrder() { return order; }
    public int getLineNumber() { return lineNumber; }
    public String getItemReference() { return itemReference; }
    public OrderItemType getItemType() { return itemType; }
    public Long getCartItemId() { return cartItemId; }
    public Long getProductId() { return productId; }
    public Long getVariantId() { return variantId; }
    public String getSku() { return sku; }
    public String getTitle() { return title; }
    public String getProductName() { return productName; }
    public String getVariantLabel() { return variantLabel; }
    public String getSize() { return size; }
    public String getColor() { return color; }
    public String getCategoryName() { return categoryName; }
    public String getImageUrl() { return imageUrl; }
    public String getPricingMode() { return pricingMode; }
    public int getQuantity() { return quantity; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public BigDecimal getLineTotal() { return lineTotal; }
    public String getPendingCharges() { return pendingCharges; }
    public String getDetails() { return details; }
    public boolean isDesignRequired() { return designRequired; }
    public List<OrderItemComponent> getComponents() { return components; }
    public List<OrderItemCustomization> getCustomizations() { return customizations; }
}
