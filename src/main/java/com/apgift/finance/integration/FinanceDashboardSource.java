package com.apgift.finance.integration;

import com.apgift.catalog.dashboard.DashboardData.DailySales;
import com.apgift.catalog.dashboard.DashboardData.FinanceSummary;
import com.apgift.catalog.dashboard.DashboardSources;
import com.apgift.finance.api.FinancialSummaryService;
import com.apgift.finance.api.FinancialSummaryService.CustomerFigures;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

/**
 * Feeds the Module 2 owner dashboard (A02): sales of orders confirmed in the range, current customer outstanding
 * balance, receipts awaiting verification and daily sales. The dashboard only displays these figures.
 */
@Component
public class FinanceDashboardSource implements DashboardSources.Finance {

    private final FinancialSummaryService summaries;

    public FinanceDashboardSource(FinancialSummaryService summaries) {
        this.summaries = summaries;
    }

    @Override
    public FinanceSummary summary(LocalDate from, LocalDate to) {
        var s = summaries.customerSummary(from, to);
        CustomerFigures c = s.customers();
        return new FinanceSummary(c.confirmedSales(), c.outstandingNow(), c.awaitingVerification(),
                s.daily().stream().map(d -> new DailySales(d.date(), d.sales())).toList());
    }
}
