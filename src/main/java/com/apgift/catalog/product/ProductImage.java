package com.apgift.catalog.product;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A product photo stored through the shared FileStorageService (public file). The first image is the cover. */
@Entity
@Table(name = "product_images")
public class ProductImage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false, updatable = false)
    private Product product;

    @Column(name = "stored_file_id", nullable = false, updatable = false)
    private Long storedFileId;

    @Column(name = "file_public_id", nullable = false, updatable = false)
    private UUID filePublicId;

    @Column(name = "variant_id")
    private Long variantId;

    @Column(name = "alt_text", length = 150)
    private String altText;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ProductImage() {
    }

    ProductImage(Product product, Long storedFileId, UUID filePublicId, Long variantId, String altText,
            int displayOrder, Instant createdAt) {
        this.product = product;
        this.storedFileId = storedFileId;
        this.filePublicId = filePublicId;
        this.variantId = variantId;
        this.altText = altText;
        this.displayOrder = displayOrder;
        this.createdAt = createdAt;
    }

    void setDisplayOrder(int displayOrder) {
        this.displayOrder = displayOrder;
    }

    public Long getId() {
        return id;
    }

    public Long getStoredFileId() {
        return storedFileId;
    }

    public UUID getFilePublicId() {
        return filePublicId;
    }

    public Long getVariantId() {
        return variantId;
    }

    public String getAltText() {
        return altText;
    }

    public int getDisplayOrder() {
        return displayOrder;
    }
}
