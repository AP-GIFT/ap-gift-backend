package com.apgift.inventory.purchase;

import com.apgift.catalog.api.CatalogLookupService;
import com.apgift.catalog.api.CatalogLookupService.VariantSnapshot;
import com.apgift.catalog.product.FulfilmentType;
import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.exception.ResourceNotFoundException;
import com.apgift.common.response.PageResponse;
import com.apgift.common.util.BusinessTime;
import com.apgift.inventory.integration.SupplierPaymentInfoProvider;
import com.apgift.inventory.integration.SupplierPaymentInfoProvider.PurchasePayment;
import com.apgift.inventory.purchase.PurchaseDtos.CancelRequest;
import com.apgift.inventory.purchase.PurchaseDtos.ItemRequest;
import com.apgift.inventory.purchase.PurchaseDtos.ItemView;
import com.apgift.inventory.purchase.PurchaseDtos.PurchaseDetail;
import com.apgift.inventory.purchase.PurchaseDtos.PurchaseRequest;
import com.apgift.inventory.purchase.PurchaseDtos.PurchaseRow;
import com.apgift.inventory.purchase.PurchaseDtos.PurchaseSummary;
import com.apgift.inventory.purchase.PurchaseDtos.ReceiptLineRequest;
import com.apgift.inventory.purchase.PurchaseDtos.ReceiptLineView;
import com.apgift.inventory.purchase.PurchaseDtos.ReceiptRequest;
import com.apgift.inventory.purchase.PurchaseDtos.ReceiptView;
import com.apgift.inventory.stock.InventoryBalance;
import com.apgift.inventory.stock.StockLedger;
import com.apgift.inventory.supplier.Supplier;
import com.apgift.inventory.supplier.SupplierRepository;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Purchases, editing, cancellation and stock receiving (A08 Purchases). */
@Service
public class PurchaseService {

    private static final BigDecimal MAX_TOTAL = new BigDecimal("9999999999.99");

    private final PurchaseRepository purchases;
    private final StockReceiptRepository receipts;
    private final SupplierRepository suppliers;
    private final CatalogLookupService catalog;
    private final StockLedger ledger;
    private final BusinessTime time;
    private final AuditLogService audit;
    private final ObjectProvider<SupplierPaymentInfoProvider> payments;
    private final AuditorAware<String> auditor;

    public PurchaseService(PurchaseRepository purchases, StockReceiptRepository receipts,
            SupplierRepository suppliers, CatalogLookupService catalog, StockLedger ledger, BusinessTime time,
            AuditLogService audit, ObjectProvider<SupplierPaymentInfoProvider> payments,
            AuditorAware<String> auditor) {
        this.auditor = auditor;
        this.purchases = purchases;
        this.receipts = receipts;
        this.suppliers = suppliers;
        this.catalog = catalog;
        this.ledger = ledger;
        this.time = time;
        this.audit = audit;
        this.payments = payments;
    }

    public record Filter(String q, Long supplierId, ReceivingStatus status, java.time.LocalDate from,
            java.time.LocalDate to) {
    }

    // ---------- queries ----------

    @Transactional(readOnly = true)
    public PageResponse<PurchaseRow> list(Filter f, int page, int size) {
        Page<Purchase> result = purchases.findAll(spec(f), PageRequest.of(Math.max(0, page), Math.clamp(size, 1, 100),
                Sort.by(Sort.Order.desc("purchaseDate"), Sort.Order.desc("id"))));
        Map<Long, PurchasePayment> pay = paymentInfo(result.getContent().stream().map(Purchase::getId).toList());
        return PageResponse.from(result, p -> new PurchaseRow(p.getId(), p.getReference(), p.getSupplier().getId(),
                p.getSupplier().getName(), p.getPurchaseDate(), p.getItems().size(), p.orderedUnits(),
                p.getTotalCost(), p.getReceivingStatus(), pay.get(p.getId())));
    }

    @Transactional(readOnly = true)
    public PurchaseDetail get(long id) {
        return detail(require(id));
    }

    @Transactional(readOnly = true)
    public PurchaseSummary summary() {
        SupplierPaymentInfoProvider provider = payments.getIfAvailable();
        BigDecimal outstanding = null;
        if (provider != null) {
            try {
                outstanding = provider.totalOutstanding();
            } catch (RuntimeException ex) {
                outstanding = null;
            }
        }
        return new PurchaseSummary(purchases.count(),
                purchases.totalValue(),
                purchases.countByReceivingStatusIn(
                        EnumSet.of(ReceivingStatus.PENDING_RECEIPT, ReceivingStatus.PARTIALLY_RECEIVED)),
                outstanding, provider != null);
    }

    // ---------- commands ----------

    @Transactional
    public PurchaseDetail create(PurchaseRequest r) {
        Supplier supplier = activeSupplier(r.supplierId());
        validateDates(r);
        String reference = "AP-P-%d-%04d".formatted(time.today().getYear(), purchases.nextReferenceNumber());
        Purchase p = new Purchase(reference);
        p.updateHeader(supplier, r.purchaseDate(), r.expectedDate(), strip(r.supplierInvoiceNo()), strip(r.notes()));
        applyItems(p, r.items());
        p.recalculate();
        purchases.saveAndFlush(p);
        audit.record("PURCHASE_CREATED", "PURCHASE", p.getId(),
                Map.of("reference", reference, "totalCost", p.getTotalCost().toPlainString()));
        return detail(p);
    }

    @Transactional
    public PurchaseDetail update(long id, PurchaseRequest r) {
        Purchase p = purchases.lockById(id).orElseThrow(() -> new ResourceNotFoundException("Purchase", id));
        if (r.version() == null || r.version() != p.getVersion()) {
            throw stale();
        }
        if (p.getReceivingStatus() == ReceivingStatus.CANCELLED || p.getReceivingStatus() == ReceivingStatus.RECEIVED) {
            throw new BusinessRuleException("PURCHASE_LOCKED", "Received or cancelled purchases cannot be edited.");
        }
        Supplier supplier = p.getSupplier();
        if (!supplier.getId().equals(r.supplierId())) {
            if (p.hasReceipts()) {
                throw new BusinessRuleException("PURCHASE_HAS_RECEIPTS",
                        "The supplier cannot be changed after stock was received.");
            }
            supplier = activeSupplier(r.supplierId());
        }
        validateDates(r);
        p.updateHeader(supplier, r.purchaseDate(), r.expectedDate(), strip(r.supplierInvoiceNo()), strip(r.notes()));
        applyItems(p, r.items());
        p.recalculate();
        purchases.saveAndFlush(p);
        audit.record("PURCHASE_UPDATED", "PURCHASE", p.getId(),
                Map.of("reference", p.getReference(), "totalCost", p.getTotalCost().toPlainString()));
        return detail(p);
    }

    @Transactional
    public PurchaseDetail cancel(long id, CancelRequest r) {
        Purchase p = purchases.lockById(id).orElseThrow(() -> new ResourceNotFoundException("Purchase", id));
        if (r.version() == null || r.version() != p.getVersion()) {
            throw stale();
        }
        if (p.getReceivingStatus() == ReceivingStatus.CANCELLED) {
            throw new ConflictException("PURCHASE_ALREADY_CANCELLED", "This purchase is already cancelled.");
        }
        if (p.hasReceipts()) {
            throw new BusinessRuleException("PURCHASE_HAS_RECEIPTS",
                    "Stock was already received for this purchase, so it cannot be cancelled.");
        }
        p.cancel(time.now(), strip(r.reason()));
        purchases.saveAndFlush(p);
        audit.record("PURCHASE_CANCELLED", "PURCHASE", p.getId(), Map.of("reference", p.getReference()));
        return detail(p);
    }

    /**
     * Records one supplier delivery. Accepted units increase on-hand stock (and the moving average cost); damaged
     * and missing units are recorded but never enter stock. The purchase row lock plus the unique receipt key make
     * repeated or concurrent submissions of the same receipt fail with 409 DUPLICATE_RECEIPT.
     */
    @Transactional
    public PurchaseDetail receive(long id, ReceiptRequest r, String headerKey) {
        String key = strip(r.receiptKey() != null ? r.receiptKey() : headerKey);
        if (key == null) {
            throw new BusinessRuleException("RECEIPT_KEY_REQUIRED",
                    "A receipt key (Idempotency-Key header) is required to prevent duplicate receipts.");
        }
        if (key.length() > 80) {
            throw new BusinessRuleException("RECEIPT_KEY_REQUIRED", "The receipt key is too long.");
        }
        Purchase p = purchases.lockById(id).orElseThrow(() -> new ResourceNotFoundException("Purchase", id));
        if (receipts.existsByPurchaseIdAndReceiptKey(p.getId(), key)) {
            throw new ConflictException("DUPLICATE_RECEIPT", "This receipt was already recorded.");
        }
        if (p.getReceivingStatus() == ReceivingStatus.CANCELLED) {
            throw new BusinessRuleException("PURCHASE_CANCELLED", "Stock cannot be received for a cancelled purchase.");
        }
        if (p.getReceivingStatus() == ReceivingStatus.RECEIVED) {
            throw new ConflictException("PURCHASE_ALREADY_RECEIVED", "All items of this purchase were already received.");
        }
        java.time.LocalDate receivedDate = r.receivedDate() == null ? time.today() : r.receivedDate();
        if (receivedDate.isAfter(time.today())) {
            throw new BusinessRuleException("INVALID_RECEIPT_DATE", "The received date cannot be in the future.");
        }
        Map<Long, PurchaseItem> items = p.getItems().stream()
                .collect(Collectors.toMap(PurchaseItem::getId, Function.identity()));
        Set<Long> seen = new HashSet<>();
        Map<Long, Long> acceptedVariants = new TreeMap<>();
        for (ReceiptLineRequest line : r.lines()) {
            PurchaseItem item = items.get(line.purchaseItemId());
            if (item == null) {
                throw new BusinessRuleException("INVALID_RECEIPT_ITEM", "An item does not belong to this purchase.");
            }
            if (!seen.add(line.purchaseItemId())) {
                throw new BusinessRuleException("INVALID_RECEIPT_ITEM", "Each purchase item can appear only once.");
            }
            int total = line.acceptedQuantity() + line.damagedQuantity() + line.missingQuantity();
            if (total > item.remaining()) {
                throw new BusinessRuleException("RECEIPT_EXCEEDS_REMAINING", "Only " + item.remaining()
                        + " unit(s) of " + item.getProductName() + " are still expected.");
            }
            if (line.acceptedQuantity() > 0) {
                acceptedVariants.put(item.getVariantId(), item.getProductId());
            }
        }
        List<ReceiptLineRequest> lines = r.lines().stream()
                .filter(l -> l.acceptedQuantity() + l.damagedQuantity() + l.missingQuantity() > 0).toList();
        if (lines.isEmpty()) {
            throw new BusinessRuleException("EMPTY_RECEIPT", "Enter at least one received, damaged or missing unit.");
        }
        Map<Long, InventoryBalance> balances = acceptedVariants.isEmpty() ? Map.of() : ledger.lock(acceptedVariants);
        StockReceipt receipt = new StockReceipt(p.getId(), key, receivedDate, strip(r.notes()), time.now(),
                actor());
        for (ReceiptLineRequest line : lines) {
            PurchaseItem item = items.get(line.purchaseItemId());
            item.record(line.acceptedQuantity(), line.damagedQuantity(), line.missingQuantity());
            receipt.getItems().add(new StockReceiptItem(item, line.acceptedQuantity(), line.damagedQuantity(),
                    line.missingQuantity()));
            if (line.acceptedQuantity() > 0) {
                InventoryBalance b = balances.get(item.getVariantId());
                if (!b.isTracked()) {
                    throw new BusinessRuleException("VARIANT_NOT_TRACKED",
                            item.getProductName() + " is not tracked in inventory. Turn tracking on first.");
                }
                ledger.receive(b, line.acceptedQuantity(), item.getUnitCost(), "PURCHASE", p.getReference(),
                        "Received " + receivedDate);
            }
        }
        receipts.saveAndFlush(receipt);
        p.recalculate();
        purchases.saveAndFlush(p);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("reference", p.getReference());
        details.put("receiptId", receipt.getId());
        details.put("acceptedUnits", lines.stream().mapToInt(ReceiptLineRequest::acceptedQuantity).sum());
        details.put("damagedUnits", lines.stream().mapToInt(ReceiptLineRequest::damagedQuantity).sum());
        details.put("missingUnits", lines.stream().mapToInt(ReceiptLineRequest::missingQuantity).sum());
        audit.record("STOCK_RECEIVED", "PURCHASE", p.getId(), details);
        return detail(p);
    }

    // ---------- helpers ----------

    private void applyItems(Purchase p, List<ItemRequest> requested) {
        Map<Long, ItemRequest> byVariant = new LinkedHashMap<>();
        for (ItemRequest i : requested) {
            if (byVariant.put(i.variantId(), i) != null) {
                throw new BusinessRuleException("DUPLICATE_PURCHASE_ITEM", "Each product variant can appear only once.");
            }
        }
        Map<Long, VariantSnapshot> variants = catalog.findVariants(byVariant.keySet()).stream()
                .collect(Collectors.toMap(VariantSnapshot::variantId, Function.identity()));
        Map<Long, PurchaseItem> existing = new HashMap<>();
        p.getItems().forEach(i -> existing.put(i.getVariantId(), i));

        for (PurchaseItem item : existing.values()) {
            ItemRequest req = byVariant.get(item.getVariantId());
            if (item.processed() > 0) {
                if (req == null) {
                    throw new BusinessRuleException("PURCHASE_ITEM_RECEIVED",
                            item.getProductName() + " was already received and cannot be removed.");
                }
                if (req.quantity() < item.processed()) {
                    throw new BusinessRuleException("PURCHASE_ITEM_RECEIVED", "The quantity of "
                            + item.getProductName() + " cannot be lower than the " + item.processed()
                            + " unit(s) already processed.");
                }
                if (item.getAcceptedQuantity() > 0 && req.unitCost().compareTo(item.getUnitCost()) != 0) {
                    throw new BusinessRuleException("RECEIVED_COST_LOCKED", "The unit cost of "
                            + item.getProductName() + " cannot change after units were received.");
                }
            }
        }
        p.getItems().removeIf(i -> !byVariant.containsKey(i.getVariantId()));
        int lineNo = 1;
        for (ItemRequest req : byVariant.values()) {
            PurchaseItem item = existing.get(req.variantId());
            if (item == null) {
                VariantSnapshot v = variants.get(req.variantId());
                if (v == null) {
                    throw new BusinessRuleException("PRODUCT_NOT_AVAILABLE", "A selected product variant does not exist.");
                }
                if (v.fulfilmentType() != FulfilmentType.STOCKED) {
                    throw new BusinessRuleException("VARIANT_NOT_STOCKED",
                            v.productName() + " is made to order and is not purchased into stock.");
                }
                item = new PurchaseItem(p, v.variantId(), v.productId(), v.productName(), v.variantLabel(), v.sku());
                p.getItems().add(item);
            }
            item.update(req.quantity(), com.apgift.common.util.Money.of(req.unitCost()), lineNo++);
        }
        if (PurchaseCosts.total(p.getItems()).compareTo(MAX_TOTAL) > 0) {
            throw new BusinessRuleException("PURCHASE_TOO_LARGE", "The purchase total is too large.");
        }
    }

    private void validateDates(PurchaseRequest r) {
        if (r.purchaseDate().isAfter(time.today())) {
            throw new BusinessRuleException("INVALID_PURCHASE_DATE", "The purchase date cannot be in the future.");
        }
        if (r.expectedDate() != null && r.expectedDate().isBefore(r.purchaseDate())) {
            throw new BusinessRuleException("INVALID_PURCHASE_DATE",
                    "The expected delivery date cannot be before the purchase date.");
        }
    }

    private Supplier activeSupplier(Long id) {
        Supplier s = suppliers.findById(id).orElseThrow(() -> new ResourceNotFoundException("Supplier", id));
        if (!s.isActive()) {
            throw new BusinessRuleException("SUPPLIER_INACTIVE", "This supplier is inactive.");
        }
        return s;
    }

    private Purchase require(long id) {
        return purchases.findById(id).orElseThrow(() -> new ResourceNotFoundException("Purchase", id));
    }

    private PurchaseDetail detail(Purchase p) {
        SupplierPaymentInfoProvider provider = payments.getIfAvailable();
        PurchasePayment payment = paymentInfo(List.of(p.getId())).get(p.getId());
        List<ItemView> items = p.getItems().stream().map(i -> new ItemView(i.getId(), i.getVariantId(),
                i.getProductId(), i.getProductName(), i.getVariantLabel(), i.getSku(), i.getOrderedQuantity(),
                i.getUnitCost(), i.getLineTotal(), i.getAcceptedQuantity(), i.getDamagedQuantity(),
                i.getMissingQuantity(), i.remaining())).toList();
        List<ReceiptView> receiptViews = p.getId() == null ? List.of()
                : receipts.findByPurchaseIdOrderByCreatedAtAscIdAsc(p.getId()).stream()
                        .map(rc -> new ReceiptView(rc.getId(), rc.getReceiptKey(), rc.getReceivedDate(), rc.getNotes(),
                                rc.getCreatedAt(), rc.getCreatedBy(), rc.getItems().stream()
                                        .map(ri -> new ReceiptLineView(ri.getPurchaseItemId(), ri.getVariantId(),
                                                ri.getAcceptedQuantity(), ri.getDamagedQuantity(),
                                                ri.getMissingQuantity(), ri.getUnitCost())).toList())).toList();
        return new PurchaseDetail(p.getId(), p.getReference(), p.getSupplier().getId(), p.getSupplier().getName(),
                p.getSupplier().isActive(), p.getPurchaseDate(), p.getExpectedDate(), p.getSupplierInvoiceNo(),
                p.getNotes(), p.getReceivingStatus(), p.getTotalCost(), p.orderedUnits(),
                p.getItems().stream().mapToInt(PurchaseItem::getAcceptedQuantity).sum(),
                p.getItems().stream().mapToInt(PurchaseItem::getDamagedQuantity).sum(),
                p.getItems().stream().mapToInt(PurchaseItem::getMissingQuantity).sum(), items, receiptViews, payment,
                provider != null, p.getCancelledAt(), p.getCancelReason(), p.getCreatedAt(), p.getCreatedBy(),
                p.getVersion());
    }

    private Map<Long, PurchasePayment> paymentInfo(List<Long> ids) {
        SupplierPaymentInfoProvider provider = payments.getIfAvailable();
        if (provider == null || ids.isEmpty()) {
            return Map.of();
        }
        try {
            Map<Long, PurchasePayment> result = provider.forPurchases(ids);
            return result == null ? Map.of() : result;
        } catch (RuntimeException ex) {
            return Map.of();
        }
    }

    private static Specification<Purchase> spec(Filter f) {
        return (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            var supplier = root.join("supplier", JoinType.INNER);
            if (f.q() != null && !f.q().isBlank()) {
                String like = "%" + f.q().strip().toLowerCase(Locale.ROOT).replace("%", "\\%").replace("_", "\\_") + "%";
                where.add(cb.or(cb.like(cb.lower(root.get("reference")), like),
                        cb.like(cb.lower(supplier.get("name")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("supplierInvoiceNo"), "")), like)));
            }
            if (f.supplierId() != null) {
                where.add(cb.equal(supplier.get("id"), f.supplierId()));
            }
            if (f.status() != null) {
                where.add(cb.equal(root.get("receivingStatus"), f.status()));
            }
            if (f.from() != null) {
                where.add(cb.greaterThanOrEqualTo(root.get("purchaseDate"), f.from()));
            }
            if (f.to() != null) {
                where.add(cb.lessThanOrEqualTo(root.get("purchaseDate"), f.to()));
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
    }

    private String actor() {
        return auditor.getCurrentAuditor().orElse("system");
    }

    private static ConflictException stale() {
        return new ConflictException("STALE_DATA", "This record was changed by someone else. Reload and try again.");
    }

    private static String strip(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
