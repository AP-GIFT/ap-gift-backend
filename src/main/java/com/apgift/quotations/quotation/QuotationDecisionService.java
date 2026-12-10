package com.apgift.quotations.quotation;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.util.BusinessTime;
import com.apgift.orders.api.OrderContracts.AcceptedQuotation;
import com.apgift.orders.api.OrderContracts.OrderSummary;
import com.apgift.orders.api.OrderLifecycleService;
import com.apgift.orders.api.OrderQueryService;
import com.apgift.quotations.quotation.QuotationDtos.CustomerQuotations;
import com.apgift.quotations.quotation.QuotationDtos.DecisionRequest;
import com.apgift.quotations.quotation.QuotationDtos.QuotationView;
import com.apgift.quotations.quotation.QuotationDtos.ValidationView;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Customer side of quotations (C18). Only the order's customer may decide, only on the current sent version, only
 * once, and only before it expires. Acceptance runs in one transaction with Module 4's confirmation (which reserves
 * stock through Module 6, validates the date through Module 8 and creates the payment obligation in Module 7): if any
 * step fails, nothing is recorded.
 */
@Service
public class QuotationDecisionService {

    private final QuotationRepository quotations;
    private final QuotationDecisionRepository decisions;
    private final QuotationViews views;
    private final QuotationChecks checks;
    private final OrderQueryService orders;
    private final OrderLifecycleService lifecycle;
    private final BusinessTime time;
    private final AuditLogService audit;

    public QuotationDecisionService(QuotationRepository quotations, QuotationDecisionRepository decisions,
            QuotationViews views, QuotationChecks checks, OrderQueryService orders, OrderLifecycleService lifecycle,
            BusinessTime time, AuditLogService audit) {
        this.quotations = quotations;
        this.decisions = decisions;
        this.views = views;
        this.checks = checks;
        this.orders = orders;
        this.lifecycle = lifecycle;
        this.time = time;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public CustomerQuotations forCustomer(String reference, long customerId) {
        if (!orders.isOwnedBy(reference, customerId)) {
            throw notFound();
        }
        OrderSummary order = orders.requireByReference(reference);
        List<QuotationView> versions = views.customer(
                quotations.findByOrderIdOrderByVersionNumberDesc(order.orderId()), order.status());
        QuotationView current = versions.stream().filter(QuotationView::current).findFirst().orElse(null);
        return new CustomerQuotations(order.reference(), order.status(), order.requestedDeliveryDate(),
                order.paymentMethod(), current, versions);
    }

    @Transactional
    public CustomerQuotations decide(long quotationId, DecisionRequest r, long customerId) {
        long orderId = quotations.findOrderIdById(quotationId).orElseThrow(QuotationDecisionService::notFound);
        // same lock order as sending: every version of the order, so a decision never races a new version
        List<Quotation> all = quotations.lockAllForOrder(orderId);
        Quotation q = all.stream().filter(x -> x.getId().equals(quotationId)).findFirst()
                .orElseThrow(QuotationDecisionService::notFound);
        if (!q.getCustomerId().equals(customerId) || q.getStatus() == QuotationStatus.DRAFT) {
            throw notFound();
        }
        if (decisions.findByQuotationId(q.getId()).isPresent()) {
            throw new ConflictException("QUOTATION_ALREADY_DECIDED",
                    "You already responded to this quotation version.");
        }
        if (r.versionNumber() != q.getVersionNumber()) {
            throw new ConflictException("QUOTATION_VERSION_MISMATCH",
                    "This is not the quotation version you reviewed. Reload to see the latest version.");
        }
        if (q.getStatus() == QuotationStatus.SUPERSEDED
                || all.stream().anyMatch(o -> o.getVersionNumber() > q.getVersionNumber()
                        && o.getStatus() != QuotationStatus.DRAFT)) {
            throw new ConflictException("QUOTATION_OUTDATED",
                    "A newer quotation version was sent. Review the latest version instead.");
        }
        if (q.getStatus() != QuotationStatus.SENT) {
            throw new ConflictException("QUOTATION_NOT_OPEN", "This quotation is no longer open for a decision.");
        }
        if (q.isExpired(time.today())) {
            throw new ConflictException("QUOTATION_EXPIRED", "This quotation expired on " + q.getValidUntil()
                    + ". Ask AP Gift for a revised quotation.");
        }
        OrderSummary order = orders.requireByReference(q.getOrderReference());
        if (!"AWAITING_CUSTOMER_ACCEPTANCE".equals(order.status())) {
            throw new ConflictException("ORDER_NOT_AWAITING_ACCEPTANCE",
                    "This request is no longer waiting for your decision.");
        }
        String message = r.message() == null || r.message().isBlank() ? null : r.message().trim();
        Instant now = time.now();
        switch (r.decision()) {
            case ACCEPTED -> accept(q, order);
            case CHANGES_REQUESTED -> {
                if (message == null || message.length() < 3) {
                    throw new BusinessRuleException("CHANGE_DETAILS_REQUIRED", "Tell us what you would like to change.");
                }
                lifecycle.markQuotationChangesRequested(order.reference(),
                        "Changes requested for quotation version " + q.getVersionNumber() + ": " + message);
            }
            case DECLINED -> {
                lifecycle.declineQuotation(order.reference(), message == null
                        ? "Quotation " + q.getReference() + " declined by the customer."
                        : "Quotation declined: " + message);
                all.stream().filter(o -> o.getStatus() == QuotationStatus.DRAFT)
                        .forEach(o -> o.close(QuotationStatus.WITHDRAWN, now));
            }
        }
        q.close(QuotationStatus.valueOf(r.decision().name()), now);
        decisions.saveAndFlush(new QuotationDecision(q.getId(), r.decision(), customerId, message, now));
        quotations.flush();
        audit.record("QUOTATION_" + r.decision().name(), "QUOTATION", q.getId(),
                Map.of("reference", q.getReference(), "order", order.reference()));
        return forCustomer(order.reference(), customerId);
    }

    /** Revalidates availability and the delivery date, then confirms the order through Module 4 (same transaction). */
    private void accept(Quotation q, OrderSummary order) {
        ValidationView check = checks.validate(q, order);
        check.lines().stream().filter(l -> !l.ok()).findFirst().ifPresent(l -> {
            throw new BusinessRuleException("QUOTATION_ITEM_UNAVAILABLE", l.title() + " is no longer available ("
                    + l.message() + "). AP Gift will send a revised quotation.");
        });
        if (!check.deliveryOk()) {
            throw new BusinessRuleException("DELIVERY_DATE_UNAVAILABLE", "The proposed delivery date is no longer "
                    + "available (" + check.deliveryMessage() + "). AP Gift will send a revised quotation.");
        }
        lifecycle.confirmAcceptedQuotation(new AcceptedQuotation(order.reference(), q.getTotal(),
                q.getProposedDeliveryDate(), q.getReference(), q.getExtraPreparationDays(),
                QuotationChecks.stockLines(q)));
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "QUOTATION_NOT_FOUND", "This quotation was not found.");
    }
}
