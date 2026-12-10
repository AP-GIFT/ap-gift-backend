package com.apgift.quotations.job;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class JobDtos {

    private JobDtos() {
    }

    public record CreateJobRequest(
            @NotBlank @Size(max = 40) String orderReference,
            @Size(max = 80) String orderItemReference,
            @NotNull JobType jobType,
            @Size(max = 200) String title,
            @Size(max = 1000) String description,
            Long providerId,
            @Min(1) @Max(999) Integer quantity,
            @NotNull LocalDate dueDate,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal estimatedCost,
            @Size(max = 500) String note) {
    }

    /**
     * Edit and status update in one call (PATCH semantics: null fields stay unchanged). {@code internal=true} removes
     * the provider. {@code actualCost} can be recorded once.
     */
    public record UpdateJobRequest(
            @Size(max = 200) String title,
            @Size(max = 1000) String description,
            Long providerId,
            Boolean internal,
            @Min(1) @Max(999) Integer quantity,
            LocalDate dueDate,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal estimatedCost,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal actualCost,
            JobStatus status,
            @Size(max = 500) String note,
            Long version) {
    }

    public record ProviderRef(long id, String name, String serviceType, String phone, boolean active) {
    }

    /** Module 3 design state for design-dependent jobs (read through DesignApprovalService). */
    public record DesignRef(UUID designId, String status, Integer currentVersion, Integer approvedVersion) {
    }

    public record JobRow(long id, String reference, String orderReference, String orderItemReference,
            String jobType, String title, ProviderRef provider, boolean internal, int quantity, LocalDate dueDate,
            boolean overdue, String status, String displayStatus, boolean designApprovalRequired,
            DesignRef design, BigDecimal estimatedCost, BigDecimal actualCost, Instant updatedAt, long version) {
    }

    public record HistoryEntry(String fromStatus, String toStatus, String note, Instant createdAt) {
    }

    public record JobView(JobRow job, String description, String orderStatus, String orderItemTitle,
            LocalDate orderDeliveryDate, Integer printingDesignVersion, Instant actualCostRecordedAt,
            Instant startedAt, Instant completedAt, Instant cancelledAt, List<String> allowedStatuses,
            String startBlockedReason, List<HistoryEntry> history) {
    }

    public record JobSummary(long pending, long awaitingDesignApproval, long inProgress, long overdue) {
    }

    public record JobPage(List<JobRow> content, int page, int size, long totalElements, int totalPages,
            JobSummary summary) {
    }
}
