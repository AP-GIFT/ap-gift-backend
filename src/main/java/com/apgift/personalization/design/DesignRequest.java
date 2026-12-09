package com.apgift.personalization.design;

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
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Design approval for one personalized order item (for example a printed mug). Linked to the order item by
 * reference only; Module 4 owns orders. Every version and all feedback are kept.
 */
@Entity
@Table(name = "design_requests")
public class DesignRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, updatable = false)
    private UUID publicId;

    @Column(name = "subject_type", nullable = false, length = 20, updatable = false)
    private String subjectType;

    @Column(name = "subject_reference", nullable = false, length = 80, updatable = false)
    private String subjectReference;

    @Column(name = "customer_user_id", nullable = false, updatable = false)
    private Long customerUserId;

    @Column(name = "product_name", nullable = false, length = 160)
    private String productName;

    @Column(name = "customer_instructions", length = 2000)
    private String customerInstructions;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DesignStatus status;

    @Column(name = "current_version", nullable = false)
    private int currentVersion;

    @Column(name = "approved_version")
    private Integer approvedVersion;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    @OneToMany(mappedBy = "request", cascade = CascadeType.ALL)
    @OrderBy("versionNumber")
    private List<DesignVersion> versions = new ArrayList<>();

    protected DesignRequest() {
    }

    DesignRequest(String subjectType, String subjectReference, long customerUserId, String productName,
            String instructions, Instant now) {
        this.publicId = UUID.randomUUID();
        this.subjectType = subjectType;
        this.subjectReference = subjectReference;
        this.customerUserId = customerUserId;
        this.productName = productName;
        this.customerInstructions = instructions;
        this.status = DesignStatus.AWAITING_DESIGN;
        this.createdAt = now;
        this.updatedAt = now;
    }

    DesignVersion addVersion(Long fileId, String ownerNote, long uploadedBy, Instant now) {
        versions.forEach(DesignVersion::supersede);
        currentVersion++;
        DesignVersion created = new DesignVersion(this, currentVersion, fileId, ownerNote, uploadedBy, now);
        versions.add(created);
        status = DesignStatus.AWAITING_CUSTOMER;
        updatedAt = now;
        return created;
    }

    void approve(DesignVersion current, long customerId, Instant now) {
        current.decide(DesignVersionStatus.APPROVED, customerId, now);
        status = DesignStatus.APPROVED;
        approvedVersion = current.getVersionNumber();
        approvedAt = now;
        updatedAt = now;
    }

    void requestChanges(DesignVersion current, long customerId, Instant now) {
        current.decide(DesignVersionStatus.CHANGES_REQUESTED, customerId, now);
        status = DesignStatus.CHANGES_REQUESTED;
        updatedAt = now;
    }

    void cancel(Instant now) {
        status = DesignStatus.CANCELLED;
        updatedAt = now;
    }

    DesignVersion current() {
        return versions.stream().filter(v -> v.getVersionNumber() == currentVersion).findFirst().orElse(null);
    }

    public Long getId() {
        return id;
    }

    public UUID getPublicId() {
        return publicId;
    }

    public String getSubjectType() {
        return subjectType;
    }

    public String getSubjectReference() {
        return subjectReference;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public String getProductName() {
        return productName;
    }

    public String getCustomerInstructions() {
        return customerInstructions;
    }

    public DesignStatus getStatus() {
        return status;
    }

    public int getCurrentVersion() {
        return currentVersion;
    }

    public Integer getApprovedVersion() {
        return approvedVersion;
    }

    public Instant getApprovedAt() {
        return approvedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public List<DesignVersion> getVersions() {
        return versions;
    }
}
