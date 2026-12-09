package com.apgift.orders.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/** A gift box product or special item, copied at submission. */
@Entity
@Table(name = "order_item_components")
public class OrderItemComponent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_item_id", nullable = false, updatable = false)
    private OrderItem item;
    @Column(nullable = false, updatable = false)
    private int position;
    @Column(name = "component_type", nullable = false, updatable = false, length = 20)
    private String componentType;
    @Column(name = "product_id", updatable = false)
    private Long productId;
    @Column(name = "variant_id", updatable = false)
    private Long variantId;
    @Column(updatable = false, length = 40)
    private String sku;
    @Column(nullable = false, updatable = false, length = 200)
    private String name;
    @Column(name = "variant_label", updatable = false, length = 120)
    private String variantLabel;
    @Column(nullable = false, updatable = false)
    private int quantity;
    @Column(name = "unit_price", precision = 12, scale = 2, updatable = false)
    private BigDecimal unitPrice;
    @Column(name = "line_total", precision = 12, scale = 2, updatable = false)
    private BigDecimal lineTotal;
    @Column(updatable = false, length = 2000)
    private String details;

    protected OrderItemComponent() {
    }

    public OrderItemComponent(String componentType, Long productId, Long variantId, String sku, String name,
            String variantLabel, int quantity, BigDecimal unitPrice, BigDecimal lineTotal, String details) {
        this.componentType = componentType;
        this.productId = productId;
        this.variantId = variantId;
        this.sku = sku;
        this.name = name;
        this.variantLabel = variantLabel;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.lineTotal = lineTotal;
        this.details = details;
    }

    void attachTo(OrderItem item, int position) {
        this.item = item;
        this.position = position;
    }

    public String getComponentType() { return componentType; }
    public Long getProductId() { return productId; }
    public Long getVariantId() { return variantId; }
    public String getSku() { return sku; }
    public String getName() { return name; }
    public String getVariantLabel() { return variantLabel; }
    public int getQuantity() { return quantity; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public BigDecimal getLineTotal() { return lineTotal; }
    public String getDetails() { return details; }
}
