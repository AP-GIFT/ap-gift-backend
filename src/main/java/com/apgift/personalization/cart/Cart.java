package com.apgift.personalization.cart;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A shopping cart of one guest (identified by a random token whose SHA-256 hash is stored) or one customer.
 * Carts never reserve stock. {@code revision} changes with every content change so checkout can detect edits.
 */
@Entity
@Table(name = "carts")
public class Cart {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, updatable = false)
    private UUID publicId;

    @Column(name = "guest_token_hash", length = 64)
    private String guestTokenHash;

    @Column(name = "customer_user_id")
    private Long customerUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private CartStatus status;

    @Column(name = "merged_into_id")
    private Long mergedIntoId;

    @Column(nullable = false)
    private long revision;

    @Column(name = "last_activity_at", nullable = false)
    private Instant lastActivityAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Top-level items only; gift box components hang off their box. */
    @OneToMany(mappedBy = "cart", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<CartItem> items = new ArrayList<>();

    protected Cart() {
    }

    static Cart guest(String tokenHash, Instant now) {
        Cart cart = new Cart();
        cart.publicId = UUID.randomUUID();
        cart.guestTokenHash = tokenHash;
        cart.status = CartStatus.ACTIVE;
        cart.createdAt = now;
        cart.updatedAt = now;
        cart.lastActivityAt = now;
        return cart;
    }

    /** Records a content change. */
    void touch(Instant now) {
        revision++;
        updatedAt = now;
        lastActivityAt = now;
    }

    void markMergedInto(Cart target, Instant now) {
        status = CartStatus.MERGED;
        guestTokenHash = null;
        mergedIntoId = target.getId();
        updatedAt = now;
    }

    boolean isGuest() {
        return customerUserId == null;
    }

    boolean isExpired(Instant now, java.time.Duration ttl) {
        return lastActivityAt.plus(ttl).isBefore(now);
    }

    void seen(Instant now) {
        lastActivityAt = now;
    }

    public Long getId() {
        return id;
    }

    public UUID getPublicId() {
        return publicId;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public CartStatus getStatus() {
        return status;
    }

    public long getRevision() {
        return revision;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public List<CartItem> getItems() {
        return items;
    }

    List<CartItem> activeItems() {
        return items.stream().filter(i -> i.getState() == CartItemState.ACTIVE).toList();
    }
}
