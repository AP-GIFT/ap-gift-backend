package com.apgift.finance.expense;

import com.apgift.common.audit.AuditableEntity;
import com.apgift.common.util.Money;
import com.apgift.finance.payable.PayoutMethod;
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
 * A business expense. Linked to an order it is a direct cost of that order (counted once, in that order's costing);
 * otherwise it is a general operating expense. Voided expenses stay in the list and history.
 */
@Entity
@Table(name = "expenses")
public class Expense extends AuditableEntity {

    public enum Status {
        ACTIVE,
        VOIDED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false, length = 20)
    private String reference;

    @Column(name = "expense_date", nullable = false)
    private LocalDate expenseDate;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;

    @Column(nullable = false, length = 150)
    private String payee;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, length = 20)
    private PayoutMethod paymentMethod;

    @Column(name = "order_id")
    private Long orderId;

    @Column(name = "order_reference", length = 40)
    private String orderReference;

    @Column(name = "external_reference", length = 100)
    private String externalReference;

    @Column(length = 1000)
    private String notes;

    @Column(name = "receipt_file_id")
    private Long receiptFileId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Column(name = "void_reason", length = 300)
    private String voidReason;

    @Column(name = "voided_at")
    private Instant voidedAt;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 100)
    private String idempotencyKey;

    protected Expense() {
    }

    public Expense(String reference, String idempotencyKey) {
        this.reference = reference;
        this.idempotencyKey = idempotencyKey;
    }

    public void apply(LocalDate expenseDate, Long categoryId, String payee, BigDecimal amount,
            PayoutMethod paymentMethod, Long orderId, String orderReference, String externalReference, String notes) {
        this.expenseDate = expenseDate;
        this.categoryId = categoryId;
        this.payee = payee;
        this.amount = Money.of(amount);
        this.paymentMethod = paymentMethod;
        this.orderId = orderId;
        this.orderReference = orderReference;
        this.externalReference = externalReference;
        this.notes = notes;
    }

    public void attachReceipt(Long fileId) {
        this.receiptFileId = fileId;
    }

    public void voidExpense(String reason, Instant at) {
        this.status = Status.VOIDED;
        this.voidReason = reason;
        this.voidedAt = at;
    }

    public boolean isActive() {
        return status == Status.ACTIVE;
    }

    public Long getId() {
        return id;
    }

    public String getReference() {
        return reference;
    }

    public LocalDate getExpenseDate() {
        return expenseDate;
    }

    public Long getCategoryId() {
        return categoryId;
    }

    public String getPayee() {
        return payee;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public PayoutMethod getPaymentMethod() {
        return paymentMethod;
    }

    public Long getOrderId() {
        return orderId;
    }

    public String getOrderReference() {
        return orderReference;
    }

    public String getExternalReference() {
        return externalReference;
    }

    public String getNotes() {
        return notes;
    }

    public Long getReceiptFileId() {
        return receiptFileId;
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

    public String getIdempotencyKey() {
        return idempotencyKey;
    }
}
