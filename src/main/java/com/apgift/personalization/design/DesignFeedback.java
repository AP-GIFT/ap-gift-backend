package com.apgift.personalization.design;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

/** Feedback on a design version: owner notes, customer change requests and approvals. Append-only. */
@Entity
@Table(name = "design_feedback")
public class DesignFeedback {

    public enum Kind {
        OWNER_NOTE,
        CHANGE_REQUEST,
        APPROVAL
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "design_version_id", nullable = false, updatable = false)
    private DesignVersion version;

    @Column(name = "author_user_id", nullable = false, updatable = false)
    private Long authorUserId;

    @Column(name = "author_role", nullable = false, length = 10, updatable = false)
    private String authorRole;

    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private Kind kind;

    @Column(length = 2000, updatable = false)
    private String message;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected DesignFeedback() {
    }

    DesignFeedback(DesignVersion version, long authorUserId, String authorRole, Kind kind, String message,
            Instant now) {
        this.version = version;
        this.authorUserId = authorUserId;
        this.authorRole = authorRole;
        this.kind = kind;
        this.message = message;
        this.createdAt = now;
    }

    public String getAuthorRole() {
        return authorRole;
    }

    public Kind getKind() {
        return kind;
    }

    public String getMessage() {
        return message;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
