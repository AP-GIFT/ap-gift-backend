package com.apgift.delivery.record;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Append-only delivery history. Internal notes are never shown to customers. */
@Entity
@Table(name = "delivery_events")
public class DeliveryEvent {

    public enum Type { CREATED, SCHEDULED, COURIER_ASSIGNED, STATUS_CHANGED, UPDATE, COST_RECORDED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "delivery_id", nullable = false, updatable = false)
    private Long deliveryId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, updatable = false, length = 30)
    private Type type;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false, length = 30)
    private DeliveryStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", updatable = false, length = 30)
    private DeliveryStatus toStatus;

    @Column(name = "customer_visible", nullable = false, updatable = false)
    private boolean customerVisible;

    @Column(name = "customer_message", updatable = false, length = 300)
    private String customerMessage;

    @Column(name = "internal_note", updatable = false, length = 500)
    private String internalNote;

    @Column(name = "actor_user_id", updatable = false)
    private Long actorUserId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected DeliveryEvent() {
    }

    public DeliveryEvent(long deliveryId, Type type, DeliveryStatus from, DeliveryStatus to, String customerMessage,
            String internalNote, Long actorUserId, Instant occurredAt) {
        this.deliveryId = deliveryId;
        this.type = type;
        this.fromStatus = from;
        this.toStatus = to;
        this.customerMessage = customerMessage;
        this.customerVisible = customerMessage != null && !customerMessage.isBlank();
        this.internalNote = internalNote;
        this.actorUserId = actorUserId;
        this.occurredAt = occurredAt;
    }

    public Long getId() { return id; }
    public Long getDeliveryId() { return deliveryId; }
    public Type getType() { return type; }
    public DeliveryStatus getFromStatus() { return fromStatus; }
    public DeliveryStatus getToStatus() { return toStatus; }
    public boolean isCustomerVisible() { return customerVisible; }
    public String getCustomerMessage() { return customerMessage; }
    public String getInternalNote() { return internalNote; }
    public Long getActorUserId() { return actorUserId; }
    public Instant getOccurredAt() { return occurredAt; }
}
