package com.apgift.finance.payable;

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

/**
 * Money paid by the shop to a supplier (for a purchase) or a service provider (for an outsourced job). Amounts never
 * change; a mistaken payment is voided with a reason and stays visible in the history.
 */
@Entity
@Table(name = "payable_payments")
public class PayablePayment extends AuditableEntity {

    public enum Status {
        ACTIVE,
        VOIDED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "payee_type", nullable = false, updatable = false, length = 20)
    private PayeeType payeeType;

    @Column(name = "purchase_id", updatable = false)
    private Long purchaseId;

    @Column(name = "job_id", updatable = false)
    private Long jobId;

    @Column(name = "payee_id", nullable = false, updatable = false)
    private Long payeeId;

    @Column(name = "payee_name", nullable = false, updatable = false, length = 150)
    private String payeeName;

    @Column(name = "source_reference", nullable = false, updatable = false, length = 40)
    private String sourceReference;

    @Column(nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "paid_on", nullable = false, updatable = false)
    private LocalDate paidOn;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, updatable = false, length = 20)
    private PayoutMethod paymentMethod;

    @Column(updatable = false, length = 100)
    private String reference;

    @Column(updatable = false, length = 500)
    private String notes;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 100)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Column(name = "void_reason", length = 300)
    private String voidReason;

    @Column(name = "voided_at")
    private Instant voidedAt;

    @Column(name = "voided_by")
    private Long voidedBy;

    @Column(name = "recorded_by", nullable = false, updatable = false)
    private Long recordedBy;

    protected PayablePayment() {
    }

    public PayablePayment(PayeeType payeeType, Long purchaseId, Long jobId, Long payeeId, String payeeName,
            String sourceReference, BigDecimal amount, LocalDate paidOn, PayoutMethod paymentMethod, String reference,
            String notes, String idempotencyKey, Long recordedBy) {
        this.payeeType = payeeType;
        this.purchaseId = purchaseId;
        this.jobId = jobId;
        this.payeeId = payeeId;
        this.payeeName = payeeName;
        this.sourceReference = sourceReference;
        this.amount = Money.of(amount);
        this.paidOn = paidOn;
        this.paymentMethod = paymentMethod;
        this.reference = reference;
        this.notes = notes;
        this.idempotencyKey = idempotencyKey;
        this.recordedBy = recordedBy;
    }

    public void voidPayment(String reason, Long ownerId, Instant at) {
        this.status = Status.VOIDED;
        this.voidReason = reason;
        this.voidedBy = ownerId;
        this.voidedAt = at;
    }

    public boolean isActive() {
        return status == Status.ACTIVE;
    }

    public Long getId() {
        return id;
    }

    public PayeeType getPayeeType() {
        return payeeType;
    }

    public Long getPurchaseId() {
        return purchaseId;
    }

    public Long getJobId() {
        return jobId;
    }

    public Long getPayeeId() {
        return payeeId;
    }

    public String getPayeeName() {
        return payeeName;
    }

    public String getSourceReference() {
        return sourceReference;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public LocalDate getPaidOn() {
        return paidOn;
    }

    public PayoutMethod getPaymentMethod() {
        return paymentMethod;
    }

    public String getReference() {
        return reference;
    }

    public String getNotes() {
        return notes;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public Status getStatus() {
        return status;
    }

    public String getVoidReason() {
        return voidReason;
    }

    public Instant getVoidedAt() {
        return voidedAt;
    }
}
