package com.apgift.quotations.job;

import com.apgift.common.audit.AuditableEntity;
import com.apgift.common.exception.ConflictException;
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

/** Internal or outsourced preparation job for one order (optionally one order item). */
@Entity
@Table(name = "outsourced_jobs")
public class OutsourcedJob extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, updatable = false, length = 30)
    private String reference;
    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;
    @Column(name = "order_reference", nullable = false, updatable = false, length = 40)
    private String orderReference;
    @Column(name = "order_item_reference", updatable = false, length = 80)
    private String orderItemReference;
    @Enumerated(EnumType.STRING)
    @Column(name = "job_type", nullable = false, updatable = false, length = 40)
    private JobType jobType;
    @Column(nullable = false, length = 200)
    private String title;
    @Column(length = 1000)
    private String description;
    @Column(name = "provider_id")
    private Long providerId;
    @Column(nullable = false)
    private int quantity;
    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private JobStatus status = JobStatus.PENDING;
    @Column(name = "design_approval_required", nullable = false, updatable = false)
    private boolean designApprovalRequired;
    @Column(name = "printing_design_version")
    private Integer printingDesignVersion;
    @Column(name = "estimated_cost", precision = 12, scale = 2)
    private BigDecimal estimatedCost;
    @Column(name = "actual_cost", precision = 12, scale = 2)
    private BigDecimal actualCost;
    @Column(name = "actual_cost_recorded_at")
    private Instant actualCostRecordedAt;
    @Column(name = "actual_cost_recorded_by")
    private Long actualCostRecordedBy;
    @Column(name = "started_at")
    private Instant startedAt;
    @Column(name = "completed_at")
    private Instant completedAt;
    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    protected OutsourcedJob() {
    }

    public OutsourcedJob(String reference, long orderId, String orderReference, String orderItemReference,
            JobType jobType, boolean designApprovalRequired) {
        this.reference = reference;
        this.orderId = orderId;
        this.orderReference = orderReference;
        this.orderItemReference = orderItemReference;
        this.jobType = jobType;
        this.designApprovalRequired = designApprovalRequired;
    }

    public void edit(String title, String description, Long providerId, int quantity, LocalDate dueDate,
            BigDecimal estimatedCost) {
        this.title = title;
        this.description = description;
        this.providerId = providerId;
        this.quantity = quantity;
        this.dueDate = dueDate;
        this.estimatedCost = estimatedCost;
    }

    /** Actual service cost: recorded once, never changed (database trigger enforces it as well). */
    public void recordActualCost(BigDecimal amount, Instant now, long ownerId) {
        if (actualCost != null) {
            throw new ConflictException("ACTUAL_COST_ALREADY_RECORDED",
                    "The actual cost of this job was already recorded and cannot be changed.");
        }
        this.actualCost = amount;
        this.actualCostRecordedAt = now;
        this.actualCostRecordedBy = ownerId;
    }

    public void moveTo(JobStatus to, Instant now) {
        this.status = to;
        switch (to) {
            case IN_PROGRESS -> startedAt = now;
            case COMPLETED -> completedAt = now;
            case CANCELLED -> cancelledAt = now;
            default -> { }
        }
    }

    public void recordPrintingDesignVersion(int version) {
        this.printingDesignVersion = version;
    }

    public boolean isOverdue(LocalDate today) {
        return status.isOpen() && dueDate.isBefore(today);
    }

    public Long getId() { return id; }
    public String getReference() { return reference; }
    public Long getOrderId() { return orderId; }
    public String getOrderReference() { return orderReference; }
    public String getOrderItemReference() { return orderItemReference; }
    public JobType getJobType() { return jobType; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public Long getProviderId() { return providerId; }
    public int getQuantity() { return quantity; }
    public LocalDate getDueDate() { return dueDate; }
    public JobStatus getStatus() { return status; }
    public boolean isDesignApprovalRequired() { return designApprovalRequired; }
    public Integer getPrintingDesignVersion() { return printingDesignVersion; }
    public BigDecimal getEstimatedCost() { return estimatedCost; }
    public BigDecimal getActualCost() { return actualCost; }
    public Instant getActualCostRecordedAt() { return actualCostRecordedAt; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public Instant getCancelledAt() { return cancelledAt; }
}
