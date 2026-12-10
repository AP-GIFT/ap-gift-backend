package com.apgift.quotations.quotation;

import com.apgift.common.util.BusinessTime;
import com.apgift.quotations.quotation.QuotationDtos.Availability;
import com.apgift.quotations.quotation.QuotationDtos.ChargeView;
import com.apgift.quotations.quotation.QuotationDtos.DecisionView;
import com.apgift.quotations.quotation.QuotationDtos.ItemView;
import com.apgift.quotations.quotation.QuotationDtos.QuotationView;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Builds quotation views for the owner (with availability) and the customer (customer-facing fields only). */
@Component
public class QuotationViews {

    private final QuotationDecisionRepository decisions;
    private final QuotationChecks checks;
    private final BusinessTime time;

    public QuotationViews(QuotationDecisionRepository decisions, QuotationChecks checks, BusinessTime time) {
        this.decisions = decisions;
        this.checks = checks;
        this.time = time;
    }

    public List<QuotationView> owner(List<Quotation> quotations, String orderStatus) {
        Map<Long, QuotationDecision> byQuotation = decisionsOf(quotations);
        return quotations.stream().map(q -> view(q, byQuotation.get(q.getId()), true, false, orderStatus)).toList();
    }

    public QuotationView owner(Quotation q, String orderStatus) {
        return view(q, decisions.findByQuotationId(q.getId()).orElse(null), true, false, orderStatus);
    }

    /** Customer views never include drafts or availability data. */
    public List<QuotationView> customer(List<Quotation> quotations, String orderStatus) {
        List<Quotation> visible = quotations.stream().filter(q -> q.getStatus() != QuotationStatus.DRAFT).toList();
        Map<Long, QuotationDecision> byQuotation = decisionsOf(visible);
        return visible.stream().map(q -> view(q, byQuotation.get(q.getId()), false, true, orderStatus)).toList();
    }

    private Map<Long, QuotationDecision> decisionsOf(List<Quotation> quotations) {
        return decisions.findByQuotationIdIn(quotations.stream().map(Quotation::getId).toList()).stream()
                .collect(Collectors.toMap(QuotationDecision::getQuotationId, Function.identity()));
    }

    private QuotationView view(Quotation q, QuotationDecision d, boolean ownerView, boolean customerView,
            String orderStatus) {
        LocalDate today = time.today();
        boolean expired = q.isExpired(today);
        boolean current = q.getStatus() == QuotationStatus.SENT && !expired;
        Map<Integer, Availability> availability = ownerView && q.getStatus() == QuotationStatus.DRAFT
                ? checks.availability(q.getItems()) : Map.of();
        List<ItemView> items = q.getItems().stream().map(i -> new ItemView(i.getLineNumber(),
                i.getSourceItemReference(), i.getProductId(), i.getVariantId(), i.getTitle(),
                i.getRequestedQuantity(), i.getQuantity(), i.getUnitPrice(), i.getLineTotal(), i.isSubstitution(),
                i.getNote(), availability.get(i.getLineNumber()))).toList();
        List<ChargeView> charges = q.getCharges().stream()
                .map(c -> new ChargeView(c.getChargeType().name(), c.getLabel(), c.getAmount())).toList();
        return new QuotationView(q.getId(), q.getReference(), q.getOrderReference(), q.getVersionNumber(),
                q.getStatus().name(), expired ? "EXPIRED" : q.getStatus().name(), current, q.getItemsSubtotal(),
                q.getChargesTotal(), q.deliveryCharge(), q.getTotal(), q.getCurrency(), q.getProposedDeliveryDate(),
                q.getExtraPreparationDays(), q.getValidUntil(), q.getOwnerMessage(), q.getBasedOnVersion(),
                q.getSentAt(), q.getDecidedAt(), items, charges,
                d == null ? null : new DecisionView(d.getDecision().name(), d.getMessage(), d.getDecidedAt()),
                ownerView && q.getStatus() == QuotationStatus.DRAFT && QuotationService.OPEN_ORDER.contains(orderStatus),
                customerView && current && "AWAITING_CUSTOMER_ACCEPTANCE".equals(orderStatus), q.getVersion());
    }
}
