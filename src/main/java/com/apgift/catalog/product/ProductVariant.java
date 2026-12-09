package com.apgift.catalog.product;

import com.apgift.common.audit.AuditableEntity;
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

/**
 * A sellable option of a product (size and/or colour) with its own selling price. Carts, orders and
 * stock records refer to the variant id. Variants are deactivated, never deleted.
 */
@Entity
@Table(name = "product_variants")
public class ProductVariant extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false, updatable = false)
    private Product product;

    @Column(nullable = false, length = 60, updatable = false)
    private String sku;

    @Column(name = "size_label", length = 40)
    private String sizeLabel;

    @Column(name = "color_label", length = 40)
    private String colorLabel;

    @Column(precision = 12, scale = 2)
    private BigDecimal price;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    protected ProductVariant() {
    }

    ProductVariant(Product product, String sku) {
        this.product = product;
        this.sku = sku;
    }

    void update(String sizeLabel, String colorLabel, BigDecimal price, boolean active, int displayOrder) {
        this.sizeLabel = sizeLabel;
        this.colorLabel = colorLabel;
        this.price = price;
        this.active = active;
        this.displayOrder = displayOrder;
    }

    void deactivate() {
        this.active = false;
    }

    /** "3.5 Feet / Cream", or the product name when the variant has no options. */
    public String label() {
        if (sizeLabel == null && colorLabel == null) {
            return product.getName();
        }
        if (sizeLabel == null) {
            return colorLabel;
        }
        return colorLabel == null ? sizeLabel : sizeLabel + " / " + colorLabel;
    }

    public Long getId() {
        return id;
    }

    public Product getProduct() {
        return product;
    }

    public String getSku() {
        return sku;
    }

    public String getSizeLabel() {
        return sizeLabel;
    }

    public String getColorLabel() {
        return colorLabel;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public boolean isActive() {
        return active;
    }

    public int getDisplayOrder() {
        return displayOrder;
    }
}
