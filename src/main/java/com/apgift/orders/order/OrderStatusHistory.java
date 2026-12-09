package com.apgift.orders.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Append-only order timeline. Rows with customerVisible=false are shown only to the owner. */
@Entity
@Table(name = "order_status_history")
public class OrderStatusHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;
    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false, length = 40)
    private OrderStatus fromStatus;
    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false, length = 40)
    private OrderStatus toStatus;
    @Column(updatable = false, length = 1000)
    private String note;
    @Column(name = "customer_visible", nullable = false, updatable = false)
    private boolean customerVisible;
    @Enumerated(EnumType.STRING)
    @Column(name = "actor_type", nullable = false, updatable = false, length = 20)
    private ActorType actorType;
    @Column(name = "actor_id", updatable = false)
    private Long actorId;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected OrderStatusHistory() {
    }

    public OrderStatusHistory(Long orderId, OrderStatus fromStatus, OrderStatus toStatus, String note,
            boolean customerVisible, ActorType actorType, Long actorId, Instant createdAt) {
        this.orderId = orderId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.note = note;
        this.customerVisible = customerVisible;
        this.actorType = actorType;
        this.actorId = actorId;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public OrderStatus getFromStatus() { return fromStatus; }
    public OrderStatus getToStatus() { return toStatus; }
    public String getNote() { return note; }
    public boolean isCustomerVisible() { return customerVisible; }
    public ActorType getActorType() { return actorType; }
    public Instant getCreatedAt() { return createdAt; }
}
