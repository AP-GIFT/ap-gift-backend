package com.apgift.delivery.tracking;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Short-lived tracking authorization for one order, stored only as a SHA-256 hash. */
@Entity
@Table(name = "tracking_tokens")
public class TrackingToken {

    @Id
    @Column(name = "token_hash", length = 64)
    private String tokenHash;

    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;

    @Column(name = "order_reference", nullable = false, updatable = false, length = 30)
    private String orderReference;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected TrackingToken() {
    }

    public TrackingToken(String tokenHash, long orderId, String orderReference, Instant createdAt, Instant expiresAt) {
        this.tokenHash = tokenHash;
        this.orderId = orderId;
        this.orderReference = orderReference;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public Long getOrderId() { return orderId; }
    public String getOrderReference() { return orderReference; }
    public Instant getExpiresAt() { return expiresAt; }
}
