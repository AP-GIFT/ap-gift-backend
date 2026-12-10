package com.apgift.finance.expense;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Append-only correction history of an expense: the full state after each change. */
@Entity
@Table(name = "expense_history")
public class ExpenseHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "expense_id", nullable = false, updatable = false)
    private Long expenseId;

    @Column(nullable = false, updatable = false, length = 30)
    private String action;

    @Column(nullable = false, updatable = false, columnDefinition = "text")
    private String snapshot;

    @Column(updatable = false, length = 300)
    private String reason;

    @Column(name = "actor_id", updatable = false)
    private Long actorId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ExpenseHistory() {
    }

    public ExpenseHistory(Long expenseId, String action, String snapshot, String reason, Long actorId,
            Instant createdAt) {
        this.expenseId = expenseId;
        this.action = action;
        this.snapshot = snapshot;
        this.reason = reason;
        this.actorId = actorId;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public String getAction() {
        return action;
    }

    public String getSnapshot() {
        return snapshot;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
