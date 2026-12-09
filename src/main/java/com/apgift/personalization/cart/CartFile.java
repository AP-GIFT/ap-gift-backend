package com.apgift.personalization.cart;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Links an uploaded reference image to the cart that uploaded it; only that cart may use or read it. */
@Entity
@Table(name = "cart_files")
public class CartFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "cart_id", nullable = false)
    private Long cartId;

    @Column(name = "stored_file_id", nullable = false, updatable = false)
    private Long storedFileId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CartFile() {
    }

    CartFile(Long cartId, Long storedFileId, Instant createdAt) {
        this.cartId = cartId;
        this.storedFileId = storedFileId;
        this.createdAt = createdAt;
    }

    public Long getStoredFileId() {
        return storedFileId;
    }
}
