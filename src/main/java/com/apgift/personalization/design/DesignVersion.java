package com.apgift.personalization.design;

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
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** One uploaded design version. Never edited or deleted after upload; newer versions supersede it. */
@Entity
@Table(name = "design_versions")
public class DesignVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "design_request_id", nullable = false, updatable = false)
    private DesignRequest request;

    @Column(name = "version_number", nullable = false, updatable = false)
    private int versionNumber;

    @Column(name = "file_id", nullable = false, updatable = false)
    private Long fileId;

    @Column(name = "owner_note", length = 1000, updatable = false)
    private String ownerNote;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DesignVersionStatus status;

    @Column(name = "uploaded_by", nullable = false, updatable = false)
    private Long uploadedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decided_by")
    private Long decidedBy;

    @OneToMany(mappedBy = "version", cascade = CascadeType.ALL)
    @OrderBy("id")
    private List<DesignFeedback> feedback = new ArrayList<>();

    protected DesignVersion() {
    }

    DesignVersion(DesignRequest request, int versionNumber, Long fileId, String ownerNote, long uploadedBy,
            Instant now) {
        this.request = request;
        this.versionNumber = versionNumber;
        this.fileId = fileId;
        this.ownerNote = ownerNote;
        this.status = DesignVersionStatus.AWAITING_CUSTOMER;
        this.uploadedBy = uploadedBy;
        this.createdAt = now;
    }

    void supersede() {
        if (status != DesignVersionStatus.APPROVED) {
            status = DesignVersionStatus.SUPERSEDED;
        }
    }

    void decide(DesignVersionStatus decision, long customerId, Instant now) {
        this.status = decision;
        this.decidedBy = customerId;
        this.decidedAt = now;
    }

    void addFeedback(DesignFeedback entry) {
        feedback.add(entry);
    }

    public Long getId() {
        return id;
    }

    public DesignRequest getRequest() {
        return request;
    }

    public int getVersionNumber() {
        return versionNumber;
    }

    public Long getFileId() {
        return fileId;
    }

    public String getOwnerNote() {
        return ownerNote;
    }

    public DesignVersionStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public List<DesignFeedback> getFeedback() {
        return feedback;
    }
}
