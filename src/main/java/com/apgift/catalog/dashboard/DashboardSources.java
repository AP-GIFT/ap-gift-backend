package com.apgift.catalog.dashboard;

import com.apgift.catalog.dashboard.DashboardData.DeliverySummary;
import com.apgift.catalog.dashboard.DashboardData.DesignApprovalSummary;
import com.apgift.catalog.dashboard.DashboardData.FinanceSummary;
import com.apgift.catalog.dashboard.DashboardData.InventorySummary;
import com.apgift.catalog.dashboard.DashboardData.OrderSummary;
import com.apgift.catalog.dashboard.DashboardData.QuotationSummary;
import java.time.LocalDate;

/**
 * Contracts the owner dashboard reads from the modules that own the data. Each module provides one Spring
 * bean implementing its interface; the dashboard only displays the figures and never recalculates them.
 * A missing bean is shown as an UNAVAILABLE section, never as zero or invented values.
 * Date ranges are inclusive business dates (Asia/Colombo).
 */
public final class DashboardSources {

    private DashboardSources() {
    }

    /** Module 4 (orders): order counts and the most recent orders. */
    public interface Orders {
        OrderSummary summary(LocalDate from, LocalDate to, int recentLimit);
    }

    /** Module 7 (finance): recorded sales, outstanding balances, payments awaiting verification. */
    public interface Finance {
        FinanceSummary summary(LocalDate from, LocalDate to);
    }

    /** Module 8 (delivery): upcoming deliveries from today. */
    public interface Deliveries {
        DeliverySummary upcoming(LocalDate today, int days, int limit);
    }

    /** Module 6 (inventory): low stock products. */
    public interface Inventory {
        InventorySummary lowStock(int limit);
    }

    /** Module 5 (quotations): custom requests awaiting review and overdue outsourced jobs. */
    public interface Quotations {
        QuotationSummary summary(LocalDate today);
    }

    /** Module 3 (personalization): designs waiting for customer approval. */
    public interface DesignApprovals {
        DesignApprovalSummary summary();
    }
}
