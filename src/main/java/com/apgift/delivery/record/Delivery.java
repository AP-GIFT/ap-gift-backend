package com.apgift.delivery.record;

import com.apgift.common.audit.AuditableEntity;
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
 * The delivery record of one order (one per order). The requested date is copied from the order; the confirmed date is
 * the operational delivery date set by the owner and checked with the confirmed-date rules. Courier cost is private
 * and feeds Module 7 order costing.
 */
@Entity
@Table(name = "deliveries")
public class Delivery extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;

    @Column(name = "order_reference", nullable = false, updatable = false, length = 30)
    private String orderReference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private DeliveryStatus status;

    @Column(name = "requested_date")
    private LocalDate requestedDate;

    @Column(name = "confirmed_date")
    private LocalDate confirmedDate;

    @Column(name = "courier_id")
    private Long courierId;

    @Column(name = "courier_name", length = 80)
    private String courierName;

    @Column(name = "tracking_reference", length = 80)
    private String trackingReference;

    @Column(name = "handed_over_at")
    private Instant handedOverAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "courier_cost", precision = 12, scale = 2)
    private BigDecimal courierCost;

    @Column(name = "courier_cost_recorded_at")
    private Instant courierCostRecordedAt;

    @Column(name = "customer_message", length = 300)
    private String customerMessage;

    @Column(name = "internal_note", length = 500)
    private String internalNote;

    protected Delivery() {
    }

    public Delivery(long orderId, String orderReference, LocalDate requestedDate, LocalDate confirmedDate) {
        this.orderId = orderId;
        this.orderReference = orderReference;
        this.requestedDate = requestedDate;
        this.confirmedDate = confirmedDate;
        this.status = confirmedDate == null ? DeliveryStatus.PENDING : DeliveryStatus.SCHEDULED;
    }

    public void schedule(LocalDate date) {
        this.confirmedDate = date;
    }

    public void assignCourier(Long courierId, String courierName, String trackingReference) {
        this.courierId = courierId;
        this.courierName = courierName;
        this.trackingReference = trackingReference;
    }

    public void moveTo(DeliveryStatus to, Instant at) {
        this.status = to;
        if (to == DeliveryStatus.HANDED_TO_COURIER) {
            this.handedOverAt = at;
        }
        if (to == DeliveryStatus.DELIVERED) {
            this.deliveredAt = at;
        }
    }

    public void recordCost(BigDecimal amount, Instant at) {
        this.courierCost = amount;
        this.courierCostRecordedAt = at;
    }

    public void latestUpdate(String customerMessage, String internalNote) {
        if (customerMessage != null) {
            this.customerMessage = customerMessage;
        }
        if (internalNote != null) {
            this.internalNote = internalNote;
        }
    }

    public Long getId() { return id; }
    public Long getOrderId() { return orderId; }
    public String getOrderReference() { return orderReference; }
    public DeliveryStatus getStatus() { return status; }
    public LocalDate getRequestedDate() { return requestedDate; }
    public LocalDate getConfirmedDate() { return confirmedDate; }
    public Long getCourierId() { return courierId; }
    public String getCourierName() { return courierName; }
    public String getTrackingReference() { return trackingReference; }
    public Instant getHandedOverAt() { return handedOverAt; }
    public Instant getDeliveredAt() { return deliveredAt; }
    public BigDecimal getCourierCost() { return courierCost; }
    public Instant getCourierCostRecordedAt() { return courierCostRecordedAt; }
    public String getCustomerMessage() { return customerMessage; }
    public String getInternalNote() { return internalNote; }
}
