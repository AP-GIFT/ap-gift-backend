package com.apgift.accounts.backup;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** One database backup (table "backup_records", which is itself excluded from backups). */
@Entity
@Table(name = "backup_records")
public class BackupRecord {

    public enum Status {
        RUNNING,
        CREATED,
        FAILED
    }

    public enum Trigger {
        MANUAL,
        PRE_RESTORE
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 30, updatable = false)
    private String reference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", nullable = false, length = 20, updatable = false)
    private Trigger triggerType;

    @Column(name = "file_name", length = 100)
    private String fileName;

    @Column(name = "size_bytes")
    private Long sizeBytes;

    @Column(length = 64)
    private String sha256;

    @Column(name = "schema_version", length = 50)
    private String schemaVersion;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "failure_reason", length = 300)
    private String failureReason;

    @Column(name = "created_by", updatable = false)
    private Long createdBy;

    @Column(name = "last_restored_at")
    private Instant lastRestoredAt;

    protected BackupRecord() {
    }

    BackupRecord(String reference, Trigger triggerType, Instant startedAt, Long createdBy) {
        this.reference = reference;
        this.triggerType = triggerType;
        this.status = Status.RUNNING;
        this.startedAt = startedAt;
        this.createdBy = createdBy;
        this.fileName = reference + ".dump";
    }

    void succeed(long sizeBytes, String sha256, String schemaVersion, Instant when) {
        this.status = Status.CREATED;
        this.schemaVersion = schemaVersion;
        this.sizeBytes = sizeBytes;
        this.sha256 = sha256;
        this.completedAt = when;
    }

    void fail(String reason, Instant when) {
        this.status = Status.FAILED;
        this.failureReason = reason == null ? null : reason.substring(0, Math.min(reason.length(), 300));
        this.completedAt = when;
    }

    void markRestored(Instant when) {
        this.lastRestoredAt = when;
    }

    public Long getId() {
        return id;
    }

    public String getReference() {
        return reference;
    }

    public Status getStatus() {
        return status;
    }

    public Trigger getTriggerType() {
        return triggerType;
    }

    public String getFileName() {
        return fileName;
    }

    public Long getSizeBytes() {
        return sizeBytes;
    }

    public String getSha256() {
        return sha256;
    }

    public String getSchemaVersion() {
        return schemaVersion;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public Instant getLastRestoredAt() {
        return lastRestoredAt;
    }
}
