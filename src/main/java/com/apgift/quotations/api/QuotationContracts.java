package com.apgift.quotations.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Records Module 5 shares with other modules (Module 7 costing and provider payments, dashboards, reports). */
public final class QuotationContracts {

    private QuotationContracts() {
    }

    /**
     * Cost of one preparation job. {@code actualCost} is recorded once by the owner and never changes; use it for
     * profit when present, otherwise {@code estimatedCost} is only an estimate. Cancelled jobs carry no cost.
     */
    public record JobCost(long jobId, String jobReference, long orderId, String orderReference, String jobType,
            String status, Long providerId, String providerName, BigDecimal estimatedCost, BigDecimal actualCost,
            Instant actualCostRecordedAt) {
    }

    /**
     * Outsourced and customization costs of one order for Module 7 costing.
     *
     * @param actualTotal       sum of recorded actual costs
     * @param estimatedOpenTotal sum of estimates of non-cancelled jobs that have no actual cost yet
     * @param jobsWithoutActual non-cancelled jobs whose actual cost is not recorded yet
     */
    public record OrderJobCosts(long orderId, BigDecimal actualTotal, BigDecimal estimatedOpenTotal,
            int jobsWithoutActual, List<JobCost> jobs) {
    }

    /** External provider for Module 7 provider payments (no provider accounts exist). */
    public record ProviderInfo(long id, String name, String serviceType, String contactPerson, String phone,
            String email, boolean active) {
    }

    /** The accepted quotation of a confirmed custom order, or the latest version for an unconfirmed one. */
    public record QuotationSummary(long quotationId, String reference, String orderReference, int versionNumber,
            String status, BigDecimal total, BigDecimal deliveryCharge, LocalDate proposedDeliveryDate,
            LocalDate validUntil, Instant sentAt, Instant decidedAt) {
    }
}
