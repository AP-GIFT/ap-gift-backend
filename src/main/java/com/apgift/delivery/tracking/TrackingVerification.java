package com.apgift.delivery.tracking;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One tracking lookup. A lookup whose phone number did not match is stored too (phoneMatched false, no code), so the
 * visitor cannot tell a wrong phone number from a wrong code. The typed phone number is never stored.
 */
@Entity
@Table(name = "tracking_verifications")
public class TrackingVerification {

    @Id
    private UUID id;

    @Column(name = "order_reference", nullable = false, updatable = false, length = 30)
    private String orderReference;

    @Column(name = "order_id", updatable = false)
    private Long orderId;

    @Column(name = "phone_matched", nullable = false, updatable = false)
    private boolean phoneMatched;

    @Column(name = "code_hash", length = 64)
    private String codeHash;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "max_attempts", nullable = false, updatable = false)
    private int maxAttempts;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "client_ip", updatable = false, length = 64)
    private String clientIp;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected TrackingVerification() {
    }

    public TrackingVerification(String orderReference, Long orderId, boolean phoneMatched, int maxAttempts,
            Instant createdAt, Instant expiresAt, String clientIp) {
        this.id = UUID.randomUUID();
        this.orderReference = orderReference;
        this.orderId = orderId;
        this.phoneMatched = phoneMatched;
        this.maxAttempts = maxAttempts;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.clientIp = clientIp;
    }

    public boolean isUsable(Instant now) {
        return consumedAt == null && now.isBefore(expiresAt) && attempts < maxAttempts;
    }

    public void setCodeHash(String codeHash) { this.codeHash = codeHash; }
    public void recordFailedAttempt() { this.attempts++; }
    public void consume(Instant now) { this.consumedAt = now; }

    public UUID getId() { return id; }
    public String getOrderReference() { return orderReference; }
    public Long getOrderId() { return orderId; }
    public boolean isPhoneMatched() { return phoneMatched; }
    public String getCodeHash() { return codeHash; }
    public int getAttempts() { return attempts; }
    public int getMaxAttempts() { return maxAttempts; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getConsumedAt() { return consumedAt; }
}
