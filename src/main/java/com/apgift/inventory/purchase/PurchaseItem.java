package com.apgift.inventory.purchase;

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

/** One purchased variant with its cost snapshot and receiving counters. */
@Entity
@Table(name = "purchase_items")
public class PurchaseItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "purchase_id", nullable = false, updatable = false)
    private Purchase purchase;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private Long variantId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private Long productId;

    @Column(name = "product_name", nullable = false, length = 150)
    private String productName;

    @Column(name = "variant_label", length = 100)
    private String variantLabel;

    @Column(nullable = false, length = 60)
    private String sku;

    @Column(name = "ordered_quantity", nullable = false)
    private int orderedQuantity;

    @Column(name = "unit_cost", nullable = false, precision = 12, scale = 2)
    private BigDecimal unitCost;

    @Column(name = "line_total", nullable = false, precision = 12, scale = 2)
    private BigDecimal lineTotal;

    @Column(name = "accepted_quantity", nullable = false)
    private int acceptedQuantity;

    @Column(name = "damaged_quantity", nullable = false)
    private int damagedQuantity;

    @Column(name = "missing_quantity", nullable = false)
    private int missingQuantity;

    @Column(name = "line_no", nullable = false)
    private int lineNo;

    protected PurchaseItem() {
    }

    PurchaseItem(Purchase purchase, Long variantId, Long productId, String productName, String variantLabel,
            String sku) {
        this.purchase = purchase;
        this.variantId = variantId;
        this.productId = productId;
        this.productName = productName;
        this.variantLabel = variantLabel;
        this.sku = sku;
    }

    void update(int orderedQuantity, BigDecimal unitCost, int lineNo) {
        this.orderedQuantity = orderedQuantity;
        this.unitCost = unitCost;
        this.lineTotal = PurchaseCosts.lineTotal(orderedQuantity, unitCost);
        this.lineNo = lineNo;
    }

    void record(int accepted, int damaged, int missing) {
        this.acceptedQuantity += accepted;
        this.damagedQuantity += damaged;
        this.missingQuantity += missing;
    }

    public int processed() {
        return acceptedQuantity + damagedQuantity + missingQuantity;
    }

    public int remaining() {
        return orderedQuantity - processed();
    }

    public Long getId() {
        return id;
    }

    public Long getVariantId() {
        return variantId;
    }

    public Long getProductId() {
        return productId;
    }

    public String getProductName() {
        return productName;
    }

    public String getVariantLabel() {
        return variantLabel;
    }

    public String getSku() {
        return sku;
    }

    public int getOrderedQuantity() {
        return orderedQuantity;
    }

    public BigDecimal getUnitCost() {
        return unitCost;
    }

    public BigDecimal getLineTotal() {
        return lineTotal;
    }

    public int getAcceptedQuantity() {
        return acceptedQuantity;
    }

    public int getDamagedQuantity() {
        return damagedQuantity;
    }

    public int getMissingQuantity() {
        return missingQuantity;
    }

    public int getLineNo() {
        return lineNo;
    }
}
