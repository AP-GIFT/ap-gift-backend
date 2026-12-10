package com.apgift.quotations.quotation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;

/** One product line of a quotation version. Snapshot only: catalog changes never alter a saved line. */
@Entity
@Table(name = "quotation_items")
public class QuotationItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "quotation_id", nullable = false, updatable = false)
    private Quotation quotation;
    @Column(name = "line_number", nullable = false)
    private int lineNumber;
    @Column(name = "source_item_reference", length = 80)
    private String sourceItemReference;
    @Column(name = "product_id")
    private Long productId;
    @Column(name = "variant_id")
    private Long variantId;
    @Column(nullable = false, length = 200)
    private String title;
    @Column(name = "requested_quantity")
    private Integer requestedQuantity;
    @Column(nullable = false)
    private int quantity;
    @Column(name = "unit_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal unitPrice;
    @Column(name = "line_total", nullable = false, precision = 12, scale = 2)
    private BigDecimal lineTotal;
    @Column(nullable = false)
    private boolean substitution;
    @Column(length = 500)
    private String note;

    protected QuotationItem() {
    }

    public QuotationItem(int lineNumber, String sourceItemReference, Long productId, Long variantId, String title,
            Integer requestedQuantity, int quantity, BigDecimal unitPrice, boolean substitution, String note) {
        this.lineNumber = lineNumber;
        this.sourceItemReference = sourceItemReference;
        this.productId = productId;
        this.variantId = variantId;
        this.title = title;
        this.requestedQuantity = requestedQuantity;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.lineTotal = unitPrice.multiply(BigDecimal.valueOf(quantity)).setScale(2);
        this.substitution = substitution;
        this.note = note;
    }

    void attach(Quotation quotation) {
        this.quotation = quotation;
    }

    public Long getId() { return id; }
    public int getLineNumber() { return lineNumber; }
    public String getSourceItemReference() { return sourceItemReference; }
    public Long getProductId() { return productId; }
    public Long getVariantId() { return variantId; }
    public String getTitle() { return title; }
    public Integer getRequestedQuantity() { return requestedQuantity; }
    public int getQuantity() { return quantity; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public BigDecimal getLineTotal() { return lineTotal; }
    public boolean isSubstitution() { return substitution; }
    public String getNote() { return note; }
}
