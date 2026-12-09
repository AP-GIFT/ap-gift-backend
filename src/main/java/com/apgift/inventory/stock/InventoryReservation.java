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

/** Units of one variant held for one confirmed order (or other reference). ACTIVE until released or issued. */
@Entity
@Table(name = "inventory_reservations")
public class InventoryReservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "variant_id", nullable = false, updatable = false)
    private Long variantId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private Long productId;

    @Column(nullable = false, updatable = false)
    private int quantity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReservationStatus status;

    @Column(name = "reference_type", nullable = false, updatable = false, length = 30)
    private String referenceType;

    @Column(name = "reference_id", nullable = false, updatable = false, length = 60)
    private String referenceId;

    @Column(name = "reserved_at", nullable = false, updatable = false)
    private Instant reservedAt;

    @Column(name = "released_at")
    private Instant releasedAt;

    @Column(name = "issued_at")
    private Instant issuedAt;

    @Column(name = "release_reason", length = 200)
    private String releaseReason;

    @Column(name = "issued_unit_cost", precision = 12, scale = 2)
    private BigDecimal issuedUnitCost;

    @Column(name = "created_by", nullable = false, updatable = false, length = 100)
    private String createdBy;

    protected InventoryReservation() {
    }

    InventoryReservation(InventoryBalance balance, int quantity, String referenceType, String referenceId,
            Instant now, String actor) {
        this.variantId = balance.getVariantId();
        this.productId = balance.getProductId();
        this.quantity = quantity;
        this.status = ReservationStatus.ACTIVE;
        this.referenceType = referenceType;
        this.referenceId = referenceId;
        this.reservedAt = now;
        this.createdBy = actor;
    }

    void release(Instant now, String reason) {
        this.status = ReservationStatus.RELEASED;
        this.releasedAt = now;
        this.releaseReason = reason;
    }

    void issue(Instant now, BigDecimal unitCost) {
        this.status = ReservationStatus.ISSUED;
        this.issuedAt = now;
        this.issuedUnitCost = unitCost;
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

    public int getQuantity() {
        return quantity;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public String getReferenceType() {
        return referenceType;
    }

    public String getReferenceId() {
        return referenceId;
    }

    public Instant getReservedAt() {
        return reservedAt;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public BigDecimal getIssuedUnitCost() {
        return issuedUnitCost;
    }
}
