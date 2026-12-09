package com.apgift.inventory.stock;

import com.apgift.catalog.integration.StockStatus;
import com.apgift.common.audit.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/**
 * Stock of one catalog variant. Only {@link StockLedger} changes the quantities, always under a row lock and
 * always together with a {@link StockMovement}.
 */
@Entity
@Table(name = "inventory_balances")
public class InventoryBalance extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private Long variantId;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "on_hand_quantity", nullable = false)
    private int onHandQuantity;

    @Column(name = "reserved_quantity", nullable = false)
    private int reservedQuantity;

    @Column(name = "low_stock_threshold", nullable = false)
    private int lowStockThreshold;

    @Column(nullable = false)
    private boolean tracked = true;

    @Column(name = "average_unit_cost", precision = 12, scale = 2)
    private BigDecimal averageUnitCost;

    protected InventoryBalance() {
    }

    public int available() {
        return onHandQuantity - reservedQuantity;
    }

    public StockStatus status() {
        return StockStatusRules.status(tracked, onHandQuantity, reservedQuantity, lowStockThreshold);
    }

    void changeQuantities(int onHandDelta, int reservedDelta) {
        this.onHandQuantity += onHandDelta;
        this.reservedQuantity += reservedDelta;
    }

    void setAverageUnitCost(BigDecimal averageUnitCost) {
        this.averageUnitCost = averageUnitCost;
    }

    void updateSettings(int lowStockThreshold, boolean tracked) {
        this.lowStockThreshold = lowStockThreshold;
        this.tracked = tracked;
    }

    void setProductId(Long productId) {
        this.productId = productId;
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

    public int getOnHandQuantity() {
        return onHandQuantity;
    }

    public int getReservedQuantity() {
        return reservedQuantity;
    }

    public int getLowStockThreshold() {
        return lowStockThreshold;
    }

    public boolean isTracked() {
        return tracked;
    }

    public BigDecimal getAverageUnitCost() {
        return averageUnitCost;
    }
}
