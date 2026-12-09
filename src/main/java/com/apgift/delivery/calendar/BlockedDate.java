package com.apgift.delivery.calendar;

import com.apgift.common.audit.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/** A public holiday or owner-blocked date (Asia/Colombo business date). One record per date. */
@Entity
@Table(name = "delivery_blocked_dates")
public class BlockedDate extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "blocked_date", nullable = false)
    private LocalDate date;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BlockedDateType type;

    @Column(nullable = false, length = 160)
    private String reason;

    @Column(name = "dev_fixture", nullable = false)
    private boolean devFixture;

    protected BlockedDate() {
    }

    public BlockedDate(LocalDate date, BlockedDateType type, String reason, boolean devFixture) {
        this.date = date;
        this.type = type;
        this.reason = reason;
        this.devFixture = devFixture;
    }

    public Long getId() {
        return id;
    }

    public LocalDate getDate() {
        return date;
    }

    public BlockedDateType getType() {
        return type;
    }

    public String getReason() {
        return reason;
    }

    public boolean isDevFixture() {
        return devFixture;
    }
}
