package com.apgift.quotations.quotation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/** Packaging, customization, outsourcing, delivery or other charge of a quotation version. */
@Entity
@Table(name = "quotation_charges")
public class QuotationCharge {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "quotation_id", nullable = false, updatable = false)
    private Quotation quotation;
    @Column(nullable = false)
    private int position;
    @Enumerated(EnumType.STRING)
    @Column(name = "charge_type", nullable = false, length = 30)
    private ChargeType chargeType;
    @Column(nullable = false, length = 120)
    private String label;
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    protected QuotationCharge() {
    }

    public QuotationCharge(int position, ChargeType chargeType, String label, BigDecimal amount) {
        this.position = position;
        this.chargeType = chargeType;
        this.label = label;
        this.amount = amount;
    }

    void attach(Quotation quotation) {
        this.quotation = quotation;
    }

    public Long getId() { return id; }
    public int getPosition() { return position; }
    public ChargeType getChargeType() { return chargeType; }
    public String getLabel() { return label; }
    public BigDecimal getAmount() { return amount; }
}
