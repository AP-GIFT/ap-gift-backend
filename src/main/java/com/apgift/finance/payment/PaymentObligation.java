package com.apgift.finance.payment;

import com.apgift.common.audit.AuditableEntity;
import com.apgift.common.util.Money;
import com.apgift.finance.api.OrderType;
import com.apgift.finance.api.PaymentMethod;
import com.apgift.finance.api.PaymentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/**
 * What the customer owes for one confirmed order, based on the authoritative confirmed total that Module 4 (or Module
 * 5 after quotation acceptance) supplies. One obligation per order. The status is derived from verified payments and
 * pending proofs and is separate from the order status.
 */
@Entity
@Table(name = "payment_obligations")
public class PaymentObligation extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;

    @Column(name = "order_reference", nullable = false, updatable = false, length = 40)
    private String orderReference;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private Long customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "order_type", nullable = false, updatable = false, length = 20)
    private OrderType orderType;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, length = 20)
    private PaymentMethod paymentMethod;

    @Column(name = "amount_due", nullable = false, precision = 12, scale = 2, updatable = false)
    private BigDecimal amountDue;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private PaymentStatus status;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 100)
    private String idempotencyKey;

    @Column(name = "cancelled_reason", length = 300)
    private String cancelledReason;

    protected PaymentObligation() {
    }

    public PaymentObligation(Long orderId, String orderReference, Long customerId, OrderType orderType,
            PaymentMethod paymentMethod, BigDecimal amountDue, String idempotencyKey) {
        this.orderId = orderId;
        this.orderReference = orderReference;
        this.customerId = customerId;
        this.orderType = orderType;
        this.paymentMethod = paymentMethod;
        this.amountDue = Money.of(amountDue);
        this.currency = Money.CURRENCY;
        this.status = PaymentStatus.PENDING;
        this.idempotencyKey = idempotencyKey;
    }

    public void changeStatus(PaymentStatus status) {
        this.status = status;
    }

    public void cancel(String reason) {
        this.status = PaymentStatus.CANCELLED;
        this.cancelledReason = reason;
    }

    public Long getId() {
        return id;
    }

    public Long getOrderId() {
        return orderId;
    }

    public String getOrderReference() {
        return orderReference;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public OrderType getOrderType() {
        return orderType;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public BigDecimal getAmountDue() {
        return amountDue;
    }

    public String getCurrency() {
        return currency;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getCancelledReason() {
        return cancelledReason;
    }
}
