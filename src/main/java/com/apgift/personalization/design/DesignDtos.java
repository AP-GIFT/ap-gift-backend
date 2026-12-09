package com.apgift.personalization.design;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class DesignDtos {

    private DesignDtos() {
    }

    public record ChangeRequest(@NotBlank @Size(min = 5, max = 2000) String message) {
    }

    public record ApprovalRequest(@Size(max = 2000) String comment) {
    }

    public record FeedbackView(String kind, String authorRole, String message, Instant createdAt) {
    }

    public record VersionView(int versionNumber, String status, String ownerNote, String fileUrl, String fileName,
            String contentType, Instant createdAt, Instant decidedAt, List<FeedbackView> feedback) {
    }

    /**
     * canDecide: the caller is the authorized customer and the current version waits for their decision.
     */
    public record DesignView(UUID id, String subjectType, String subjectReference, String productName,
            String customerInstructions, String status, int currentVersion, Integer approvedVersion,
            Instant approvedAt, boolean canDecide, boolean canUpload, List<VersionView> versions, Instant createdAt,
            Instant updatedAt) {
    }

    public record DesignSummary(UUID id, String subjectType, String subjectReference, String productName,
            String status, int currentVersion, Integer approvedVersion, Instant updatedAt) {
    }
}
