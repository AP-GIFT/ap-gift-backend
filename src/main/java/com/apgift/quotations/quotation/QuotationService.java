package com.apgift.quotations.quotation;

import com.apgift.catalog.api.CatalogLookupService.VariantSnapshot;
import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.exception.ResourceNotFoundException;
import com.apgift.common.util.BusinessTime;
import com.apgift.common.util.Money;
import com.apgift.orders.api.OrderContracts.OrderLine;
import com.apgift.orders.api.OrderContracts.OrderSummary;
import com.apgift.orders.api.OrderLifecycleService;
import com.apgift.orders.api.OrderQueryService;
import com.apgift.orders.order.OrderStatus;
import com.apgift.quotations.quotation.QuotationDtos.ChargeInput;
import com.apgift.quotations.quotation.QuotationDtos.DraftRequest;
import com.apgift.quotations.quotation.QuotationDtos.ItemInput;
import com.apgift.quotations.quotation.QuotationDtos.OwnerQuotations;
import com.apgift.quotations.quotation.QuotationDtos.QuotationView;
import com.apgift.quotations.quotation.QuotationDtos.SendRequest;
import com.apgift.quotations.quotation.QuotationDtos.ValidationView;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owner side of custom quotations (A05): review, drafts, versions and sending. Rules:
 * <ul>
 *   <li>Only custom requests that are not confirmed or closed get quotations; one draft per order at a time.</li>
 *   <li>A new version starts as a copy of the latest version (or of the customer's request for version 1).</li>
 *   <li>Sending re-checks catalog availability, stock and the Module 8 delivery date, supersedes the previously sent
 *       version and moves the order to AWAITING_CUSTOMER_ACCEPTANCE through Module 4. It never confirms the order.</li>
 * </ul>
 */
@Service
public class QuotationService {

    static final Set<String> OPEN_ORDER = Set.of(OrderStatus.SUBMITTED.name(), OrderStatus.UNDER_REVIEW.name(),
            OrderStatus.AWAITING_CUSTOMER_ACCEPTANCE.name());

    private final QuotationRepository quotations;
    private final QuotationViews views;
    private final QuotationChecks checks;
    private final OrderQueryService orders;
    private final OrderLifecycleService lifecycle;
    private final BusinessTime time;
    private final AuditLogService audit;
    private final int validityDays;

    public QuotationService(QuotationRepository quotations, QuotationViews views, QuotationChecks checks,
            OrderQueryService orders, OrderLifecycleService lifecycle, BusinessTime time, AuditLogService audit,
            @Value("${app.quotations.validity-days:7}") int validityDays) {
        this.quotations = quotations;
        this.views = views;
        this.checks = checks;
        this.orders = orders;
        this.lifecycle = lifecycle;
        this.time = time;
        this.audit = audit;
        this.validityDays = validityDays;
    }

    // ------------------------------------------------------------------ queries

    @Transactional(readOnly = true)
    public OwnerQuotations listForOrder(String reference) {
        OrderSummary order = orders.requireByReference(reference);
        List<Quotation> all = quotations.findByOrderIdOrderByVersionNumberDesc(order.orderId());
        String blocked = createBlockedReason(order, all);
        return new OwnerQuotations(order.reference(), order.orderType(), order.status(), blocked == null, blocked,
                views.owner(all, order.status()));
    }

    @Transactional(readOnly = true)
    public QuotationView get(long id) {
        Quotation q = require(id);
        return views.owner(q, orders.requireByReference(q.getOrderReference()).status());
    }

    @Transactional(readOnly = true)
    public ValidationView validate(long id) {
        Quotation q = require(id);
        return checks.validate(q, orders.requireByReference(q.getOrderReference()));
    }

    // ------------------------------------------------------------------ commands

    /** New draft version: version 1 from the customer's request, later versions copied from the latest one. */
    @Transactional
    public QuotationView createVersion(String reference, long ownerId) {
        OrderSummary order = orders.requireByReference(reference);
        List<Quotation> all = quotations.lockAllForOrder(order.orderId());
        String blocked = createBlockedReason(order, all);
        if (blocked != null) {
            throw new ConflictException(all.stream().anyMatch(q -> q.getStatus() == QuotationStatus.DRAFT)
                    ? "QUOTATION_DRAFT_EXISTS" : "QUOTATION_NOT_ALLOWED", blocked);
        }
        Quotation latest = all.stream().max((a, b) -> Integer.compare(a.getVersionNumber(), b.getVersionNumber()))
                .orElse(null);
        int number = latest == null ? 1 : latest.getVersionNumber() + 1;
        Quotation draft = new Quotation(order.orderId(), order.reference(), order.customerId(), number,
                latest == null ? null : latest.getVersionNumber());
        if (latest == null) {
            draft.fillDraft(itemsFromRequest(order), chargesFromRequest(order), order.requestedDeliveryDate(), 0,
                    null);
        } else {
            draft.fillDraft(copyItems(latest), copyCharges(latest), latest.getProposedDeliveryDate(),
                    latest.getExtraPreparationDays(), latest.getOwnerMessage());
        }
        quotations.saveAndFlush(draft);
        if (OrderStatus.SUBMITTED.name().equals(order.status())) {
            // the owner started reviewing the request (Module 4 validated transition)
            lifecycle.transition(order.reference(), OrderStatus.UNDER_REVIEW, null);
        }
        audit.record("QUOTATION_DRAFT_CREATED", "QUOTATION", draft.getId(),
                Map.of("reference", draft.getReference(), "order", order.reference()));
        return views.owner(draft, orders.requireByReference(reference).status());
    }

    @Transactional
    public QuotationView updateDraft(long id, DraftRequest r) {
        Quotation q = quotations.lockById(id).orElseThrow(() -> notFound(id));
        if (r.version() != null && r.version() != q.getVersion()) {
            throw new ConflictException("STALE_DATA", "This quotation was changed by someone else. Reload and try again.");
        }
        OrderSummary order = orders.requireByReference(q.getOrderReference());
        requireOpenOrder(order);
        if (q.getStatus() != QuotationStatus.DRAFT) {
            throw new ConflictException("QUOTATION_NOT_DRAFT",
                    "Only draft quotations can be changed. Create a new version to revise the quotation.");
        }
        List<QuotationItem> items = items(r.items(), order);
        List<QuotationCharge> charges = charges(r.charges());
        if (r.proposedDeliveryDate() != null && r.proposedDeliveryDate().isBefore(time.today())) {
            throw new BusinessRuleException("DELIVERY_DATE_PAST", "The proposed delivery date cannot be in the past.");
        }
        q.clearDraft();
        quotations.flush();
        q.fillDraft(items, charges, r.proposedDeliveryDate(),
                r.extraPreparationDays() == null ? 0 : r.extraPreparationDays(), blank(r.ownerMessage()));
        quotations.saveAndFlush(q);
        return views.owner(q, order.status());
    }

    @Transactional
    public QuotationView send(long id, SendRequest r, long ownerId) {
        long orderId = quotations.findOrderIdById(id).orElseThrow(() -> notFound(id));
        List<Quotation> all = quotations.lockAllForOrder(orderId);
        Quotation q = all.stream().filter(x -> x.getId().equals(id)).findFirst().orElseThrow(() -> notFound(id));
        if (r != null && r.version() != null && r.version() != q.getVersion()) {
            throw new ConflictException("STALE_DATA", "This quotation was changed by someone else. Reload and try again.");
        }
        if (q.getStatus() != QuotationStatus.DRAFT) {
            throw new ConflictException("QUOTATION_NOT_DRAFT", "This quotation version was already sent.");
        }
        OrderSummary order = orders.requireByReference(q.getOrderReference());
        requireOpenOrder(order);
        if (q.getItems().isEmpty()) {
            throw new BusinessRuleException("QUOTATION_ITEMS_REQUIRED", "Add at least one item to the quotation.");
        }
        if (q.getTotal().signum() <= 0) {
            throw new BusinessRuleException("QUOTATION_TOTAL_REQUIRED", "The quotation total must be greater than zero.");
        }
        if (q.deliveryCharge() == null) {
            throw new BusinessRuleException("DELIVERY_CHARGE_REQUIRED",
                    "Add the delivery charge (enter 0.00 if delivery is free).");
        }
        if (q.getProposedDeliveryDate() == null) {
            throw new BusinessRuleException("DELIVERY_DATE_REQUIRED", "Choose the proposed delivery date.");
        }
        requireAvailable(q);
        checks.checkDelivery(q, order, q.getProposedDeliveryDate());
        LocalDate today = time.today();
        LocalDate validUntil = r == null || r.validUntil() == null ? today.plusDays(validityDays) : r.validUntil();
        if (validUntil.isBefore(today)) {
            throw new BusinessRuleException("VALID_UNTIL_PAST", "The quotation must be valid until today or later.");
        }
        if (validUntil.isAfter(q.getProposedDeliveryDate())) {
            validUntil = q.getProposedDeliveryDate();
        }
        Instant now = time.now();
        for (Quotation other : all) {
            if (other.getStatus() == QuotationStatus.SENT) {
                other.close(QuotationStatus.SUPERSEDED, now);
            }
        }
        quotations.flush();
        q.markSent(now, validUntil, ownerId);
        quotations.saveAndFlush(q);
        lifecycle.markQuotationSent(order.reference(), q.getReference());
        audit.record("QUOTATION_SENT", "QUOTATION", q.getId(), Map.of("reference", q.getReference(),
                "total", q.getTotal().toPlainString(), "version", q.getVersionNumber()));
        return views.owner(q, orders.requireByReference(order.reference()).status());
    }

    // ------------------------------------------------------------------ helpers

    private void requireAvailable(Quotation q) {
        ValidationView v = checks.validate(q, orders.requireByReference(q.getOrderReference()));
        v.lines().stream().filter(l -> !l.ok()).findFirst().ifPresent(l -> {
            throw new BusinessRuleException("QUOTATION_ITEM_UNAVAILABLE", l.title() + ": " + l.message());
        });
    }

    private String createBlockedReason(OrderSummary order, List<Quotation> all) {
        if (!"CUSTOM".equals(order.orderType())) {
            return "Standard orders are confirmed at checkout and have no quotation.";
        }
        if (!OPEN_ORDER.contains(order.status())) {
            return "This request is " + order.status().toLowerCase().replace('_', ' ') + "; no new quotation can be made.";
        }
        if (all.stream().anyMatch(q -> q.getStatus() == QuotationStatus.DRAFT)) {
            return "A draft version already exists. Edit or send it first.";
        }
        return null;
    }

    private static void requireOpenOrder(OrderSummary order) {
        if (!OPEN_ORDER.contains(order.status())) {
            throw new BusinessRuleException("ORDER_NOT_OPEN_FOR_QUOTATION",
                    "Order " + order.reference() + " is no longer waiting for a quotation.");
        }
    }

    private List<QuotationItem> itemsFromRequest(OrderSummary order) {
        Map<Long, VariantSnapshot> variants = checks.variants(order.lines().stream()
                .filter(l -> l.variantId() != null).collect(Collectors.toMap(OrderLine::variantId, l -> 0,
                        (a, b) -> a)));
        List<QuotationItem> items = new ArrayList<>();
        int n = 1;
        for (OrderLine l : order.lines()) {
            VariantSnapshot v = l.variantId() == null ? null : variants.get(l.variantId());
            BigDecimal price = l.unitPrice() != null ? l.unitPrice()
                    : v != null && v.unitPrice() != null ? v.unitPrice() : BigDecimal.ZERO;
            items.add(new QuotationItem(n++, l.itemReference(), l.productId(), l.variantId(), truncate(l.title(), 200),
                    l.quantity(), l.quantity(), Money.of(price), false, null));
        }
        return items;
    }

    private static List<QuotationCharge> chargesFromRequest(OrderSummary order) {
        List<QuotationCharge> charges = new ArrayList<>();
        charges.add(new QuotationCharge(1, ChargeType.DELIVERY, ChargeType.DELIVERY.label(),
                order.deliveryCharge() == null ? BigDecimal.ZERO.setScale(2) : Money.of(order.deliveryCharge())));
        return charges;
    }

    private static List<QuotationItem> copyItems(Quotation from) {
        return from.getItems().stream().map(i -> new QuotationItem(i.getLineNumber(), i.getSourceItemReference(),
                i.getProductId(), i.getVariantId(), i.getTitle(), i.getRequestedQuantity(), i.getQuantity(),
                i.getUnitPrice(), i.isSubstitution(), i.getNote())).toList();
    }

    private static List<QuotationCharge> copyCharges(Quotation from) {
        return from.getCharges().stream().map(c -> new QuotationCharge(c.getPosition(), c.getChargeType(),
                c.getLabel(), c.getAmount())).toList();
    }

    private List<QuotationItem> items(List<ItemInput> inputs, OrderSummary order) {
        Map<String, OrderLine> source = new HashMap<>();
        order.lines().forEach(l -> source.put(l.itemReference(), l));
        Map<Long, VariantSnapshot> variants = new HashMap<>(checks.variants(inputs.stream()
                .filter(i -> i.variantId() != null)
                .collect(Collectors.toMap(ItemInput::variantId, i -> 0, (a, b) -> a))));
        List<QuotationItem> items = new ArrayList<>();
        int n = 1;
        for (ItemInput in : inputs) {
            OrderLine src = null;
            if (in.sourceItemReference() != null && !in.sourceItemReference().isBlank()) {
                src = source.get(in.sourceItemReference().trim());
                if (src == null) {
                    throw new BusinessRuleException("ORDER_ITEM_NOT_FOUND",
                            "Line " + n + " refers to an item that is not part of this request.");
                }
            }
            Long productId = null;
            String title = blank(in.title());
            // a line that keeps the requested item without naming a variant keeps the requested variant
            Long variantId = in.variantId() != null ? in.variantId() : src == null ? null : src.variantId();
            if (title == null && src != null && java.util.Objects.equals(variantId, src.variantId())) {
                title = src.title();
            }
            if (variantId != null && !variants.containsKey(variantId)) {
                variants.putAll(checks.variants(Map.of(variantId, 0)));
            }
            if (variantId != null) {
                VariantSnapshot v = variants.get(variantId);
                if (v == null) {
                    throw new BusinessRuleException("PRODUCT_NOT_FOUND", "Line " + n + ": product not found.");
                }
                productId = v.productId();
                if (title == null) {
                    title = v.variantLabel() == null || v.variantLabel().isBlank() ? v.productName()
                            : v.productName() + " · " + v.variantLabel();
                }
            }
            if (title == null) {
                title = src != null ? src.title() : null;
            }
            if (title == null) {
                throw new BusinessRuleException("ITEM_TITLE_REQUIRED", "Line " + n + ": enter the item name.");
            }
            if (variantId == null && src != null) {
                productId = src.productId();
            }
            boolean substitution = src == null
                    || variantId != null && !variantId.equals(src.variantId());
            items.add(new QuotationItem(n, src == null ? null : src.itemReference(), productId, variantId,
                    truncate(title, 200), src == null ? null : src.quantity(), in.quantity(), Money.of(in.unitPrice()),
                    substitution, blank(in.note())));
            n++;
        }
        return items;
    }

    private static List<QuotationCharge> charges(List<ChargeInput> inputs) {
        if (inputs.stream().filter(c -> c.type() == ChargeType.DELIVERY).count() > 1) {
            throw new BusinessRuleException("DUPLICATE_DELIVERY_CHARGE", "Add only one delivery charge.");
        }
        List<QuotationCharge> charges = new ArrayList<>();
        int n = 1;
        for (ChargeInput c : inputs) {
            String label = blank(c.label()) == null ? c.type().label() : c.label().trim();
            charges.add(new QuotationCharge(n++, c.type(), label, Money.of(c.amount())));
        }
        return charges;
    }

    Quotation require(long id) {
        return quotations.findById(id).orElseThrow(() -> notFound(id));
    }

    static ResourceNotFoundException notFound(long id) {
        return new ResourceNotFoundException("Quotation", id);
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
