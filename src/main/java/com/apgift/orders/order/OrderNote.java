package com.apgift.orders.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Owner-only internal note. Never returned on customer endpoints. */
@Entity
@Table(name = "order_notes")
public class OrderNote {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;
    @Column(nullable = false, updatable = false, length = 2000)
    private String note;
    @Column(name = "author_id", nullable = false, updatable = false)
    private Long authorId;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected OrderNote() {
    }

    public OrderNote(Long orderId, String note, Long authorId, Instant createdAt) {
        this.orderId = orderId;
        this.note = note;
        this.authorId = authorId;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public String getNote() { return note; }
    public Instant getCreatedAt() { return createdAt; }
}
