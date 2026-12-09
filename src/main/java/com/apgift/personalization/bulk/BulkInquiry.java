package com.apgift.personalization.bulk;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A bulk purchase inquiry. Drafts belong to a cart (guests may prepare them); submitting needs a customer login
 * and gives the inquiry a reference for owner review. It is never an order or a price promise.
 */
@Entity
@Table(name = "bulk_inquiries")
public class BulkInquiry {

    public enum Status {
        DRAFT,
        SUBMITTED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, updatable = false)
    private UUID publicId;

    @Column(length = 20)
    private String reference;

    @Column(name = "cart_id", nullable = false)
    private Long cartId;

    @Column(name = "customer_user_id")
    private Long customerUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;

    @Column(name = "organization_name", length = 120)
    private String organizationName;
    @Column(name = "contact_email", length = 254)
    private String contactEmail;
    @Column(name = "contact_phone", length = 20)
    private String contactPhone;
    @Column(name = "category_id")
    private Long categoryId;
    @Column(name = "requested_products", length = 1000)
    private String requestedProducts;
    private Integer quantity;
    @Column(name = "preferred_date")
    private LocalDate preferredDate;
    @Column(name = "delivery_area", length = 120)
    private String deliveryArea;
    @Column(precision = 12, scale = 2)
    private BigDecimal budget;
    @Column(length = 1000)
    private String requirements;
    @Column(name = "reference_file_id")
    private Long referenceFileId;
    @Column(name = "submitted_at")
    private Instant submittedAt;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BulkInquiry() {
    }

    BulkInquiry(Long cartId, Instant now) {
        this.publicId = UUID.randomUUID();
        this.cartId = cartId;
        this.status = Status.DRAFT;
        this.createdAt = now;
        this.updatedAt = now;
    }

    void update(String organizationName, String contactEmail, String contactPhone, Long categoryId,
            String requestedProducts, Integer quantity, LocalDate preferredDate, String deliveryArea,
            BigDecimal budget, String requirements, Long referenceFileId, Instant now) {
        this.organizationName = organizationName;
        this.contactEmail = contactEmail;
        this.contactPhone = contactPhone;
        this.categoryId = categoryId;
        this.requestedProducts = requestedProducts;
        this.quantity = quantity;
        this.preferredDate = preferredDate;
        this.deliveryArea = deliveryArea;
        this.budget = budget;
        this.requirements = requirements;
        this.referenceFileId = referenceFileId;
        this.updatedAt = now;
    }

    void submit(long customerUserId, String reference, Instant now) {
        this.customerUserId = customerUserId;
        this.reference = reference;
        this.status = Status.SUBMITTED;
        this.submittedAt = now;
        this.updatedAt = now;
    }

    public Long getId() {
        return id;
    }

    public UUID getPublicId() {
        return publicId;
    }

    public String getReference() {
        return reference;
    }

    public Long getCartId() {
        return cartId;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public Status getStatus() {
        return status;
    }

    public String getOrganizationName() {
        return organizationName;
    }

    public String getContactEmail() {
        return contactEmail;
    }

    public String getContactPhone() {
        return contactPhone;
    }

    public Long getCategoryId() {
        return categoryId;
    }

    public String getRequestedProducts() {
        return requestedProducts;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public LocalDate getPreferredDate() {
        return preferredDate;
    }

    public String getDeliveryArea() {
        return deliveryArea;
    }

    public BigDecimal getBudget() {
        return budget;
    }

    public String getRequirements() {
        return requirements;
    }

    public Long getReferenceFileId() {
        return referenceFileId;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
