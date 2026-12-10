package com.apgift.quotations.api;

import com.apgift.quotations.api.QuotationContracts.QuotationSummary;
import com.apgift.quotations.quotation.Quotation;
import com.apgift.quotations.quotation.QuotationRepository;
import com.apgift.quotations.quotation.QuotationStatus;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only quotation data for other modules. */
@Service
public class QuotationQueryService {

    private final QuotationRepository quotations;

    public QuotationQueryService(QuotationRepository quotations) {
        this.quotations = quotations;
    }

    /** The accepted version of an order, if any. */
    @Transactional(readOnly = true)
    public Optional<QuotationSummary> acceptedForOrder(long orderId) {
        return quotations.findByOrderIdAndStatus(orderId, QuotationStatus.ACCEPTED).map(QuotationQueryService::summary);
    }

    /** The newest version of an order (drafts included), if any. */
    @Transactional(readOnly = true)
    public Optional<QuotationSummary> latestForOrder(long orderId) {
        return quotations.findFirstByOrderIdOrderByVersionNumberDesc(orderId).map(QuotationQueryService::summary);
    }

    /** Sent versions waiting for a customer decision (owner dashboard). */
    @Transactional(readOnly = true)
    public long awaitingCustomerDecision() {
        return quotations.countByStatus(QuotationStatus.SENT);
    }

    private static QuotationSummary summary(Quotation q) {
        return new QuotationSummary(q.getId(), q.getReference(), q.getOrderReference(), q.getVersionNumber(),
                q.getStatus().name(), q.getTotal(), q.deliveryCharge(), q.getProposedDeliveryDate(),
                q.getValidUntil(), q.getSentAt(), q.getDecidedAt());
    }
}
