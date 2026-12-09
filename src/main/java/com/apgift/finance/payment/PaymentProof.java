package com.apgift.finance.payment;

import com.apgift.common.audit.AuditableEntity;
import com.apgift.common.util.Money;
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
import java.time.LocalDate;
import java.util.UUID;

/** A bank transfer receipt submitted by the customer. The file is PRIVATE (customer who uploaded it and owner). */
@Entity
@Table(name = "payment_proofs")
public class PaymentProof extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, updatable = false)
    private UUID publicId;

    @Column(name = "obligation_id", nullable = false, updatable = false)
    private Long obligationId;

    @Column(name = "file_id", nullable = false, updatable = false)
    private Long fileId;

    @Column(name = "submitted_by", nullable = false, updatable = false)
    private Long submittedBy;

    @Column(name = "amount_reported", nullable = false, precision = 12, scale = 2, updatable = false)
    private BigDecimal amountReported;

    @Column(name = "transaction_reference", nullable = false, updatable = false, length = 100)
    private String transactionReference;

    @Column(name = "paid_on", nullable = false, updatable = false)
    private LocalDate paidOn;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ProofStatus status;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 100)
    private String idempotencyKey;

    @Column(name = "review_note", length = 300)
    private String reviewNote;

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    protected PaymentProof() {
    }

    public PaymentProof(Long obligationId, Long fileId, Long submittedBy, BigDecimal amountReported,
            String transactionReference, LocalDate paidOn, String idempotencyKey) {
        this.publicId = UUID.randomUUID();
        this.obligationId = obligationId;
        this.fileId = fileId;
        this.submittedBy = submittedBy;
        this.amountReported = Money.of(amountReported);
        this.transactionReference = transactionReference;
        this.paidOn = paidOn;
        this.status = ProofStatus.SUBMITTED;
        this.idempotencyKey = idempotencyKey;
    }

    public void verify(Long ownerId, Instant at) {
        this.status = ProofStatus.VERIFIED;
        this.reviewedBy = ownerId;
        this.reviewedAt = at;
    }

    public void reject(Long ownerId, Instant at, String reason) {
        this.status = ProofStatus.REJECTED;
        this.reviewedBy = ownerId;
        this.reviewedAt = at;
        this.reviewNote = reason;
    }

    public Long getId() {
        return id;
    }

    public UUID getPublicId() {
        return publicId;
    }

    public Long getObligationId() {
        return obligationId;
    }

    public Long getFileId() {
        return fileId;
    }

    public Long getSubmittedBy() {
        return submittedBy;
    }

    public BigDecimal getAmountReported() {
        return amountReported;
    }

    public String getTransactionReference() {
        return transactionReference;
    }

    public LocalDate getPaidOn() {
        return paidOn;
    }

    public ProofStatus getStatus() {
        return status;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getReviewNote() {
        return reviewNote;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }
}
