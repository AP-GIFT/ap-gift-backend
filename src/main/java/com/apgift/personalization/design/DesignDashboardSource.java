package com.apgift.personalization.design;

import com.apgift.catalog.dashboard.DashboardData.DesignApprovalSummary;
import com.apgift.catalog.dashboard.DashboardSources;
import org.springframework.stereotype.Component;

/** Owner dashboard block: designs waiting for the customer's decision. */
@Component
public class DesignDashboardSource implements DashboardSources.DesignApprovals {

    private final DesignApprovalService designs;

    public DesignDashboardSource(DesignApprovalService designs) {
        this.designs = designs;
    }

    @Override
    public DesignApprovalSummary summary() {
        return new DesignApprovalSummary(designs.pendingCustomerDecisions());
    }
}
