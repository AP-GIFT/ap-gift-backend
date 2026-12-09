package com.apgift.inventory.stock;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;

/** Immutable audit record of one stock change (never updated or deleted). */
@Entity
@Table(name = "stock_movements")
public class StockMovement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private Long variantId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private Long productId;

    @Enumerated(EnumType.STRING)
    @Column(name = "movement_type", nullable = false, updatable = false, length = 30)
    private MovementType type;

    @Column(name = "on_hand_change", nullable = false, updatable = false)
    private int onHandChange;

    @Column(name = "reserved_change", nullable = false, updatable = false)
    private int reservedChange;

    @Column(name = "on_hand_after", nullable = false, updatable = false)
    private int onHandAfter;

    @Column(name = "reserved_after", nullable = false, updatable = false)
    private int reservedAfter;

    @Enumerated(EnumType.STRING)
    @Column(updatable = false, length = 30)
    private AdjustmentReason reason;

    @Column(updatable = false, length = 500)
    private String note;

    @Column(name = "reference_type", updatable = false, length = 30)
    private String referenceType;

    @Column(name = "reference_id", updatable = false, length = 60)
    private String referenceId;

    @Column(name = "unit_cost", updatable = false, precision = 12, scale = 2)
    private BigDecimal unitCost;

    @Column(name = "average_cost_after", updatable = false, precision = 12, scale = 2)
    private BigDecimal averageCostAfter;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", nullable = false, updatable = false, length = 100)
    private String createdBy;

    protected StockMovement() {
    }

    StockMovement(InventoryBalance balance, MovementType type, int onHandChange, int reservedChange,
            AdjustmentReason reason, String note, String referenceType, String referenceId, BigDecimal unitCost,
            Instant createdAt, String createdBy) {
        this.variantId = balance.getVariantId();
        this.productId = balance.getProductId();
        this.type = type;
        this.onHandChange = onHandChange;
        this.reservedChange = reservedChange;
        this.onHandAfter = balance.getOnHandQuantity();
        this.reservedAfter = balance.getReservedQuantity();
        this.reason = reason;
        this.note = note;
        this.referenceType = referenceType;
        this.referenceId = referenceId;
        this.unitCost = unitCost;
        this.averageCostAfter = balance.getAverageUnitCost();
        this.createdAt = createdAt;
        this.createdBy = createdBy;
    }

    public Long getId() {
        return id;
    }

    public Long getVariantId() {
        return variantId;
    }

    public MovementType getType() {
        return type;
    }

    public int getOnHandChange() {
        return onHandChange;
    }

    public int getReservedChange() {
        return reservedChange;
    }

    public int getOnHandAfter() {
        return onHandAfter;
    }

    public int getReservedAfter() {
        return reservedAfter;
    }

    public AdjustmentReason getReason() {
        return reason;
    }

    public String getNote() {
        return note;
    }

    public String getReferenceType() {
        return referenceType;
    }

    public String getReferenceId() {
        return referenceId;
    }

    public BigDecimal getUnitCost() {
        return unitCost;
    }

    public BigDecimal getAverageCostAfter() {
        return averageCostAfter;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getCreatedBy() {
        return createdBy;
    }
}
