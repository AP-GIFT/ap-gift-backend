package com.apgift.finance.payment;

import com.apgift.common.util.Money;
import com.apgift.finance.api.PaymentMethod;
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
 * Immutable ledger row for money actually received or refunded. The unique
 * idempotency key and the unique proof id stop the same payment from being recorded twice.
 */
@Entity
@Table(name = "payment_transactions")
public class PaymentTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "obligation_id", nullable = false, updatable = false)
    private Long obligationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private TransactionKind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, updatable = false, length = 20)
    private PaymentMethod paymentMethod;

    @Column(nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "received_on", nullable = false, updatable = false)
    private LocalDate receivedOn;

    @Column(updatable = false, length = 100)
    private String reference;

    @Column(name = "proof_id", updatable = false)
    private Long proofId;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 100)
    private String idempotencyKey;

    @Column(name = "recorded_by", updatable = false)
    private Long recordedBy;

    @Column(updatable = false, length = 300)
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by", nullable = false, updatable = false, length = 100)
    private String createdBy;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 30)
    private PaymentChannel channel = PaymentChannel.DIRECT;

    @Column(name = "courier_name", updatable = false, length = 100)
    private String courierName;

    @Column(name = "courier_fee", updatable = false, precision = 12, scale = 2)
    private BigDecimal courierFee;

    protected PaymentTransaction() {
    }

    public static PaymentTransaction stripeCapture(Long obligationId, BigDecimal amount, LocalDate receivedOn,
            String intentId, Instant createdAt) {
        PaymentTransaction transaction = new PaymentTransaction(obligationId, TransactionKind.PAYMENT,
                PaymentMethod.STRIPE, amount, receivedOn, intentId, null, "stripe-capture:" + intentId, null,
                "Verified Stripe sandbox payment", createdAt);
        transaction.createdBy = "stripe-sandbox";
        return transaction;
    }

    public PaymentTransaction(Long obligationId, TransactionKind kind, PaymentMethod paymentMethod, BigDecimal amount,
            LocalDate receivedOn, String reference, Long proofId, String idempotencyKey, Long recordedBy,
            String notes, Instant createdAt) {
        this.obligationId = obligationId;
        this.kind = kind;
        this.paymentMethod = paymentMethod;
        this.amount = Money.of(amount);
        this.receivedOn = receivedOn;
        this.reference = reference;
        this.proofId = proofId;
        this.idempotencyKey = idempotencyKey;
        this.recordedBy = recordedBy;
        this.notes = notes;
        this.createdAt = createdAt;
        this.createdBy = String.valueOf(recordedBy);
    }

    /** Payment collected as Cash on Delivery by a courier and remitted to the shop (gross amount the customer paid). */
    public static PaymentTransaction courierRemittance(Long obligationId, BigDecimal amount, LocalDate receivedOn,
            String reference, String idempotencyKey, Long recordedBy, String notes, Instant createdAt,
            String courierName, BigDecimal courierFee) {
        PaymentTransaction t = new PaymentTransaction(obligationId, TransactionKind.PAYMENT, PaymentMethod.COD, amount,
                receivedOn, reference, null, idempotencyKey, recordedBy, notes, createdAt);
        t.channel = PaymentChannel.COURIER_REMITTANCE;
        t.courierName = courierName;
        t.courierFee = courierFee == null ? null : Money.of(courierFee);
        return t;
    }

    public PaymentChannel getChannel() {
        return channel;
    }

    public String getCourierName() {
        return courierName;
    }

    public BigDecimal getCourierFee() {
        return courierFee;
    }

    public String getNotes() {
        return notes;
    }

    public Long getRecordedBy() {
        return recordedBy;
    }

    public Long getId() {
        return id;
    }

    public Long getObligationId() {
        return obligationId;
    }

    public TransactionKind getKind() {
        return kind;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public LocalDate getReceivedOn() {
        return receivedOn;
    }

    public String getReference() {
        return reference;
    }

    public Long getProofId() {
        return proofId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
