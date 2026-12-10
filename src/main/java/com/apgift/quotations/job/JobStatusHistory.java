package com.apgift.quotations.job;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Append-only job status history. */
@Entity
@Table(name = "job_status_history")
public class JobStatusHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "job_id", nullable = false, updatable = false)
    private Long jobId;
    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false, length = 30)
    private JobStatus fromStatus;
    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false, length = 30)
    private JobStatus toStatus;
    @Column(updatable = false, length = 500)
    private String note;
    @Column(name = "actor_id", updatable = false)
    private Long actorId;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected JobStatusHistory() {
    }

    public JobStatusHistory(Long jobId, JobStatus fromStatus, JobStatus toStatus, String note, Long actorId,
            Instant createdAt) {
        this.jobId = jobId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.note = note;
        this.actorId = actorId;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public JobStatus getFromStatus() { return fromStatus; }
    public JobStatus getToStatus() { return toStatus; }
    public String getNote() { return note; }
    public Instant getCreatedAt() { return createdAt; }
}
