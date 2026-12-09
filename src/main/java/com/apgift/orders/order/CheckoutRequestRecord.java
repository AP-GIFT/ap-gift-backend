package com.apgift.orders.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Idempotency record of one checkout submission (unique per customer and Idempotency-Key). */
@Entity
@Table(name = "checkout_requests")
public class CheckoutRequestRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "customer_id", nullable = false, updatable = false)
    private Long customerId;
    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 100)
    private String idempotencyKey;
    @Column(name = "request_hash", nullable = false, updatable = false, length = 64)
    private String requestHash;
    @Column(name = "checkout_id", nullable = false, updatable = false)
    private UUID checkoutId;
    @Column(name = "standard_reference", length = 40)
    private String standardReference;
    @Column(name = "custom_reference", length = 40)
    private String customReference;
    @Column(nullable = false)
    private boolean completed;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CheckoutRequestRecord() {
    }

    public void complete(String standardReference, String customReference) {
        this.standardReference = standardReference;
        this.customReference = customReference;
        this.completed = true;
    }

    public Long getId() { return id; }
    public Long getCustomerId() { return customerId; }
    public String getRequestHash() { return requestHash; }
    public UUID getCheckoutId() { return checkoutId; }
    public String getStandardReference() { return standardReference; }
    public String getCustomReference() { return customReference; }
    public boolean isCompleted() { return completed; }
}
