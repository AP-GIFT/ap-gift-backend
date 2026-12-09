package com.apgift.accounts.verification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** One code sent to a phone number (table "phone_verification_challenges"). Stores only an HMAC of the code. */
@Entity
@Table(name = "phone_verification_challenges")
public class PhoneVerificationChallenge {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(nullable = false, length = 16, updatable = false)
    private String phone;

    @Column(name = "code_hash", nullable = false, length = 64)
    private String codeHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "max_attempts", nullable = false, updatable = false)
    private int maxAttempts;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "invalidated_at")
    private Instant invalidatedAt;

    protected PhoneVerificationChallenge() {
    }

    PhoneVerificationChallenge(Long userId, String phone, Instant createdAt, Instant expiresAt, int maxAttempts) {
        this.userId = userId;
        this.phone = phone;
        this.codeHash = "pending";
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.maxAttempts = maxAttempts;
    }

    void setCodeHash(String codeHash) {
        this.codeHash = codeHash;
    }

    boolean isOpen() {
        return consumedAt == null && invalidatedAt == null;
    }

    boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }

    boolean isLocked() {
        return attempts >= maxAttempts;
    }

    void recordFailedAttempt() {
        attempts++;
    }

    void consume(Instant now) {
        consumedAt = now;
    }

    void invalidate(Instant now) {
        if (isOpen()) {
            invalidatedAt = now;
        }
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public String getPhone() {
        return phone;
    }

    String getCodeHash() {
        return codeHash;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public int getAttempts() {
        return attempts;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }
}
