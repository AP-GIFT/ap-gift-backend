package com.apgift.inventory.purchase;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/** Accepted, damaged and missing units of one purchase item in one receipt. */
@Entity
@Table(name = "stock_receipt_items")
public class StockReceiptItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "purchase_item_id", nullable = false, updatable = false)
    private Long purchaseItemId;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private Long variantId;

    @Column(name = "accepted_quantity", nullable = false, updatable = false)
    private int acceptedQuantity;

    @Column(name = "damaged_quantity", nullable = false, updatable = false)
    private int damagedQuantity;

    @Column(name = "missing_quantity", nullable = false, updatable = false)
    private int missingQuantity;

    @Column(name = "unit_cost", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal unitCost;

    protected StockReceiptItem() {
    }

    StockReceiptItem(PurchaseItem item, int accepted, int damaged, int missing) {
        this.purchaseItemId = item.getId();
        this.variantId = item.getVariantId();
        this.acceptedQuantity = accepted;
        this.damagedQuantity = damaged;
        this.missingQuantity = missing;
        this.unitCost = item.getUnitCost();
    }

    public Long getPurchaseItemId() {
        return purchaseItemId;
    }

    public Long getVariantId() {
        return variantId;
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

    public BigDecimal getUnitCost() {
        return unitCost;
    }
}
