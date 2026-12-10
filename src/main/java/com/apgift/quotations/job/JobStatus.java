package com.apgift.quotations.job;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Job lifecycle: PENDING, IN_PROGRESS, COMPLETED; CANCELLED from any open status. */
public enum JobStatus {
    PENDING,
    IN_PROGRESS,
    COMPLETED,
    CANCELLED;

    private static final Map<JobStatus, Set<JobStatus>> MOVES = Map.of(
            PENDING, EnumSet.of(IN_PROGRESS, CANCELLED),
            IN_PROGRESS, EnumSet.of(COMPLETED, CANCELLED),
            COMPLETED, EnumSet.noneOf(JobStatus.class),
            CANCELLED, EnumSet.noneOf(JobStatus.class));

    public boolean mayMoveTo(JobStatus to) {
        return MOVES.get(this).contains(to);
    }

    public boolean isOpen() {
        return this == PENDING || this == IN_PROGRESS;
    }

    public Set<JobStatus> next() {
        return MOVES.get(this);
    }
}
