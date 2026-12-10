package com.apgift.quotations.quotation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** The customer's single decision on one quotation version (unique per version). Append-only. */
@Entity
@Table(name = "quotation_decisions")
public class QuotationDecision {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "quotation_id", nullable = false, updatable = false)
    private Long quotationId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 30)
    private DecisionType decision;
    @Column(name = "customer_id", nullable = false, updatable = false)
    private Long customerId;
    @Column(updatable = false, length = 1000)
    private String message;
    @Column(name = "decided_at", nullable = false, updatable = false)
    private Instant decidedAt;

    protected QuotationDecision() {
    }

    public QuotationDecision(Long quotationId, DecisionType decision, Long customerId, String message,
            Instant decidedAt) {
        this.quotationId = quotationId;
        this.decision = decision;
        this.customerId = customerId;
        this.message = message;
        this.decidedAt = decidedAt;
    }

    public Long getId() { return id; }
    public Long getQuotationId() { return quotationId; }
    public DecisionType getDecision() { return decision; }
    public Long getCustomerId() { return customerId; }
    public String getMessage() { return message; }
    public Instant getDecidedAt() { return decidedAt; }
}
