package com.apgift.inventory.purchase;

import com.apgift.common.audit.AuditableEntity;
import com.apgift.inventory.supplier.Supplier;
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
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * A supplier purchase. Saving a purchase never changes stock; only accepted units of a stock receipt do.
 * Payment for it is recorded by Module 7.
 */
@Entity
@Table(name = "purchases")
public class Purchase extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false, length = 20)
    private String reference;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "supplier_id", nullable = false)
    private Supplier supplier;

    @Column(name = "purchase_date", nullable = false)
    private LocalDate purchaseDate;

    @Column(name = "expected_date")
    private LocalDate expectedDate;

    @Column(name = "supplier_invoice_no", length = 60)
    private String supplierInvoiceNo;

    @Column(length = 1000)
    private String notes;

    @Enumerated(EnumType.STRING)
    @Column(name = "receiving_status", nullable = false, length = 30)
    private ReceivingStatus receivingStatus = ReceivingStatus.PENDING_RECEIPT;

    @Column(name = "total_cost", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalCost = BigDecimal.ZERO;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancel_reason", length = 300)
    private String cancelReason;

    @OneToMany(mappedBy = "purchase", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineNo")
    private List<PurchaseItem> items = new ArrayList<>();

    protected Purchase() {
    }

    Purchase(String reference) {
        this.reference = reference;
    }

    void updateHeader(Supplier supplier, LocalDate purchaseDate, LocalDate expectedDate, String supplierInvoiceNo,
            String notes) {
        this.supplier = supplier;
        this.purchaseDate = purchaseDate;
        this.expectedDate = expectedDate;
        this.supplierInvoiceNo = supplierInvoiceNo;
        this.notes = notes;
    }

    void recalculate() {
        this.totalCost = PurchaseCosts.total(items);
        if (receivingStatus == ReceivingStatus.CANCELLED) {
            return;
        }
        boolean anyProcessed = items.stream().anyMatch(i -> i.processed() > 0);
        boolean allDone = !items.isEmpty() && items.stream().allMatch(i -> i.remaining() == 0);
        receivingStatus = allDone ? ReceivingStatus.RECEIVED
                : anyProcessed ? ReceivingStatus.PARTIALLY_RECEIVED : ReceivingStatus.PENDING_RECEIPT;
    }

    void cancel(Instant now, String reason) {
        this.receivingStatus = ReceivingStatus.CANCELLED;
        this.cancelledAt = now;
        this.cancelReason = reason;
    }

    public boolean hasReceipts() {
        return items.stream().anyMatch(i -> i.processed() > 0);
    }

    public int orderedUnits() {
        return items.stream().mapToInt(PurchaseItem::getOrderedQuantity).sum();
    }

    public Long getId() {
        return id;
    }

    public String getReference() {
        return reference;
    }

    public Supplier getSupplier() {
        return supplier;
    }

    public LocalDate getPurchaseDate() {
        return purchaseDate;
    }

    public LocalDate getExpectedDate() {
        return expectedDate;
    }

    public String getSupplierInvoiceNo() {
        return supplierInvoiceNo;
    }

    public String getNotes() {
        return notes;
    }

    public ReceivingStatus getReceivingStatus() {
        return receivingStatus;
    }

    public BigDecimal getTotalCost() {
        return totalCost;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public List<PurchaseItem> getItems() {
        return items;
    }
}
