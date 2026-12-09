package com.apgift.personalization.cart;

import jakarta.persistence.CascadeType;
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
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * One cart entry: a catalog product variant (optionally personalized), a gift box (with component items and
 * personalization) or a special sourcing request. Gift box components have a parent instead of a cart.
 */
@Entity
@Table(name = "cart_items")
public class CartItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_id")
    private Cart cart;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_item_id")
    private CartItem parent;

    @Enumerated(EnumType.STRING)
    @Column(name = "item_type", nullable = false, length = 20, updatable = false)
    private CartItemType itemType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private CartItemState state;

    @Column(name = "variant_id")
    private Long variantId;

    @Column(nullable = false)
    private int quantity;

    /** Selling price when the item was added (to tell the customer about later price changes). */
    @Column(name = "added_unit_price", precision = 12, scale = 2)
    private BigDecimal addedUnitPrice;

    @Column(name = "box_occasion", length = 40)
    private String boxOccasion;
    @Column(name = "box_relationship", length = 40)
    private String boxRelationship;
    @Column(name = "box_recipient_name", length = 80)
    private String boxRecipientName;
    @Column(name = "box_style", length = 40)
    private String boxStyle;
    @Column(name = "box_colour", length = 40)
    private String boxColour;
    @Column(name = "box_wrapping", length = 40)
    private String boxWrapping;
    @Column(name = "gift_message", length = 250)
    private String giftMessage;
    @Column(length = 1000)
    private String instructions;

    @Column(name = "request_item_name", length = 120)
    private String requestItemName;
    @Column(name = "request_category_id")
    private Long requestCategoryId;
    @Column(name = "request_preferences", length = 200)
    private String requestPreferences;
    @Column(name = "request_description", length = 1000)
    private String requestDescription;
    @Column(name = "request_budget", precision = 12, scale = 2)
    private BigDecimal requestBudget;

    @Column(name = "reference_file_id")
    private Long referenceFileId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @OneToMany(mappedBy = "parent", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<CartItem> components = new ArrayList<>();

    @OneToMany(mappedBy = "item", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<CartItemCustomization> customizations = new ArrayList<>();

    protected CartItem() {
    }

    private CartItem(CartItemType type, CartItemState state, int quantity, Instant now) {
        this.itemType = type;
        this.state = state;
        this.quantity = quantity;
        this.createdAt = now;
        this.updatedAt = now;
    }

    static CartItem product(Cart cart, long variantId, int quantity, BigDecimal unitPrice, Instant now) {
        CartItem item = new CartItem(CartItemType.PRODUCT, CartItemState.ACTIVE, quantity, now);
        item.cart = cart;
        item.variantId = variantId;
        item.addedUnitPrice = unitPrice;
        return item;
    }

    static CartItem boxComponent(CartItem box, long variantId, int quantity, BigDecimal unitPrice, Instant now) {
        CartItem item = new CartItem(CartItemType.PRODUCT, CartItemState.ACTIVE, quantity, now);
        item.parent = box;
        item.variantId = variantId;
        item.addedUnitPrice = unitPrice;
        return item;
    }

    static CartItem giftBox(Cart cart, Instant now) {
        CartItem item = new CartItem(CartItemType.GIFT_BOX, CartItemState.DRAFT, 1, now);
        item.cart = cart;
        return item;
    }

    static CartItem specialRequest(Cart cart, CartItem box, Instant now) {
        CartItem item = new CartItem(CartItemType.SPECIAL_REQUEST, CartItemState.ACTIVE, 1, now);
        item.cart = box == null ? cart : null;
        item.parent = box;
        return item;
    }

    /** The cart this item belongs to, directly or through its gift box. */
    Cart owningCart() {
        return cart != null ? cart : parent.cart;
    }

    boolean isCustomized() {
        return !customizations.isEmpty();
    }

    void changed(Instant now) {
        updatedAt = now;
    }

    void setQuantity(int quantity) {
        this.quantity = quantity;
    }

    void changeVariant(long variantId, BigDecimal unitPrice) {
        this.variantId = variantId;
        this.addedUnitPrice = unitPrice;
    }

    void refreshAddedPrice(BigDecimal unitPrice) {
        this.addedUnitPrice = unitPrice;
    }

    void activate() {
        this.state = CartItemState.ACTIVE;
    }

    /** Replaces the values, updating rows in place per key (keeps the unique key constraint happy on flush). */
    void replaceCustomizations(List<CartItemCustomization> values) {
        java.util.Map<String, CartItemCustomization> incoming = new java.util.LinkedHashMap<>();
        values.forEach(v -> incoming.put(v.getFieldKey(), v));
        customizations.removeIf(existing -> !incoming.containsKey(existing.getFieldKey()));
        for (CartItemCustomization value : incoming.values()) {
            customizations.stream().filter(e -> e.getFieldKey().equals(value.getFieldKey())).findFirst()
                    .ifPresentOrElse(e -> e.copyFrom(value), () -> customizations.add(value));
        }
    }

    void personalizeBox(String occasion, String relationship, String recipientName, String style, String colour,
            String wrapping, String message, String instructions, Long referenceFileId) {
        this.boxOccasion = occasion;
        this.boxRelationship = relationship;
        this.boxRecipientName = recipientName;
        this.boxStyle = style;
        this.boxColour = colour;
        this.boxWrapping = wrapping;
        this.giftMessage = message;
        this.instructions = instructions;
        this.referenceFileId = referenceFileId;
    }

    void describeRequest(String name, Long categoryId, int quantity, String preferences, String description,
            BigDecimal budget, String notes, Long referenceFileId) {
        this.requestItemName = name;
        this.requestCategoryId = categoryId;
        this.quantity = quantity;
        this.requestPreferences = preferences;
        this.requestDescription = description;
        this.requestBudget = budget;
        this.instructions = notes;
        this.referenceFileId = referenceFileId;
    }

    public Long getId() {
        return id;
    }

    public Cart getCart() {
        return cart;
    }

    public CartItem getParent() {
        return parent;
    }

    public CartItemType getItemType() {
        return itemType;
    }

    public CartItemState getState() {
        return state;
    }

    public Long getVariantId() {
        return variantId;
    }

    public int getQuantity() {
        return quantity;
    }

    public BigDecimal getAddedUnitPrice() {
        return addedUnitPrice;
    }

    public String getBoxOccasion() {
        return boxOccasion;
    }

    public String getBoxRelationship() {
        return boxRelationship;
    }

    public String getBoxRecipientName() {
        return boxRecipientName;
    }

    public String getBoxStyle() {
        return boxStyle;
    }

    public String getBoxColour() {
        return boxColour;
    }

    public String getBoxWrapping() {
        return boxWrapping;
    }

    public String getGiftMessage() {
        return giftMessage;
    }

    public String getInstructions() {
        return instructions;
    }

    public String getRequestItemName() {
        return requestItemName;
    }

    public Long getRequestCategoryId() {
        return requestCategoryId;
    }

    public String getRequestPreferences() {
        return requestPreferences;
    }

    public String getRequestDescription() {
        return requestDescription;
    }

    public BigDecimal getRequestBudget() {
        return requestBudget;
    }

    public Long getReferenceFileId() {
        return referenceFileId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public List<CartItem> getComponents() {
        return components;
    }

    public List<CartItemCustomization> getCustomizations() {
        return customizations;
    }
}
