package com.apgift.inventory.purchase;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** One delivery from a supplier against a purchase. Immutable once saved; receiptKey blocks duplicates. */
@Entity
@Table(name = "stock_receipts")
public class StockReceipt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "purchase_id", nullable = false, updatable = false)
    private Long purchaseId;

    @Column(name = "receipt_key", nullable = false, updatable = false, length = 80)
    private String receiptKey;

    @Column(name = "received_date", nullable = false, updatable = false)
    private LocalDate receivedDate;

    @Column(updatable = false, length = 500)
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", nullable = false, updatable = false, length = 100)
    private String createdBy;

    @OneToMany(cascade = CascadeType.ALL)
    @JoinColumn(name = "stock_receipt_id", nullable = false, updatable = false)
    private List<StockReceiptItem> items = new ArrayList<>();

    protected StockReceipt() {
    }

    StockReceipt(Long purchaseId, String receiptKey, LocalDate receivedDate, String notes, Instant createdAt,
            String createdBy) {
        this.purchaseId = purchaseId;
        this.receiptKey = receiptKey;
        this.receivedDate = receivedDate;
        this.notes = notes;
        this.createdAt = createdAt;
        this.createdBy = createdBy;
    }

    public Long getId() {
        return id;
    }

    public Long getPurchaseId() {
        return purchaseId;
    }

    public String getReceiptKey() {
        return receiptKey;
    }

    public LocalDate getReceivedDate() {
        return receivedDate;
    }

    public String getNotes() {
        return notes;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public List<StockReceiptItem> getItems() {
        return items;
    }
}
