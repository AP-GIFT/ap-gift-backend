package com.apgift.quotations.job;

import com.apgift.catalog.dashboard.DashboardData.QuotationSummary;
import com.apgift.catalog.dashboard.DashboardSources;
import com.apgift.orders.api.OrderQueryService;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Owner dashboard block (Module 2 A01): custom requests awaiting review and overdue outsourced jobs. */
@Component
public class QuotationDashboardSource implements DashboardSources.Quotations {

    private final OrderQueryService orders;
    private final OutsourcedJobRepository jobs;

    public QuotationDashboardSource(OrderQueryService orders, OutsourcedJobRepository jobs) {
        this.orders = orders;
        this.jobs = jobs;
    }

    @Override
    @Transactional(readOnly = true)
    public QuotationSummary summary(LocalDate today) {
        long overdue = jobs.findByStatusIn(List.of(JobStatus.PENDING, JobStatus.IN_PROGRESS)).stream()
                .filter(j -> j.isOverdue(today)).count();
        return new QuotationSummary(orders.countCustomRequestsAwaitingReview(), overdue);
    }
}
