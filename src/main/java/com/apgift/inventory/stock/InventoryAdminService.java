package com.apgift.inventory.stock;

import com.apgift.catalog.api.CatalogLookupService;
import com.apgift.catalog.api.CatalogLookupService.VariantSnapshot;
import com.apgift.catalog.integration.StockStatus;
import com.apgift.catalog.product.FulfilmentType;
import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ResourceNotFoundException;
import com.apgift.common.response.PageResponse;
import com.apgift.inventory.stock.InventoryDtos.AdjustmentRequest;
import com.apgift.inventory.stock.InventoryDtos.InventoryRow;
import com.apgift.inventory.stock.InventoryDtos.InventorySummary;
import com.apgift.inventory.stock.InventoryDtos.MovementRow;
import com.apgift.inventory.stock.InventoryDtos.SettingsRequest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Owner inventory screens (A07): list, summary, movements, adjustments and thresholds. */
@Service
public class InventoryAdminService {

    private final InventoryBalanceRepository balances;
    private final StockMovementRepository movements;
    private final StockLedger ledger;
    private final CatalogLookupService catalog;
    private final AuditLogService audit;

    public InventoryAdminService(InventoryBalanceRepository balances, StockMovementRepository movements,
            StockLedger ledger, CatalogLookupService catalog, AuditLogService audit) {
        this.balances = balances;
        this.movements = movements;
        this.ledger = ledger;
        this.catalog = catalog;
        this.audit = audit;
    }

    /** Filters for the inventory table. Every field is optional. */
    public record Filter(String q, Long categoryId, Long productId, StockStatus status) {
    }

    @Transactional(readOnly = true)
    public PageResponse<InventoryRow> list(Filter filter, int page, int size) {
        int pageSize = Math.clamp(size, 1, 100);
        int pageNo = Math.max(0, page);
        List<InventoryRow> rows = allRows().stream().filter(r -> matches(r, filter)).toList();
        int from = Math.min(rows.size(), pageNo * pageSize);
        int to = Math.min(rows.size(), from + pageSize);
        int pages = (rows.size() + pageSize - 1) / pageSize;
        return new PageResponse<>(rows.subList(from, to), pageNo, pageSize, rows.size(), pages);
    }

    @Transactional(readOnly = true)
    public InventorySummary summary() {
        List<InventoryRow> tracked = allRows().stream().filter(InventoryRow::tracked).toList();
        Set<Long> low = new HashSet<>();
        Set<Long> out = new HashSet<>();
        long lowVariants = 0;
        long outVariants = 0;
        for (InventoryRow r : tracked) {
            if (r.stockStatus() == StockStatus.LOW_STOCK) {
                low.add(r.productId());
                lowVariants++;
            } else if (r.stockStatus() == StockStatus.OUT_OF_STOCK) {
                out.add(r.productId());
                outVariants++;
            }
        }
        return new InventorySummary(tracked.stream().map(InventoryRow::productId).distinct().count(), tracked.size(),
                tracked.stream().mapToLong(r -> Math.max(0, r.availableQuantity())).sum(),
                tracked.stream().mapToLong(InventoryRow::reservedQuantity).sum(), low.size(), lowVariants, out.size(),
                outVariants);
    }

    /** Low-stock and out-of-stock tracked variants, lowest availability first. */
    @Transactional(readOnly = true)
    public List<InventoryRow> lowStock(int limit) {
        return allRows().stream().filter(InventoryRow::tracked)
                .filter(r -> r.stockStatus() == StockStatus.LOW_STOCK || r.stockStatus() == StockStatus.OUT_OF_STOCK)
                .sorted(Comparator.comparingInt(InventoryRow::availableQuantity))
                .limit(Math.max(0, limit)).toList();
    }

    @Transactional(readOnly = true)
    public InventoryRow variant(long variantId) {
        VariantSnapshot v = requireVariant(variantId);
        return row(v, balances.findByVariantId(variantId).orElse(null));
    }

    @Transactional(readOnly = true)
    public PageResponse<MovementRow> movements(long variantId, int page, int size) {
        requireVariant(variantId);
        return PageResponse.from(movements.findByVariantIdOrderByCreatedAtDescIdDesc(variantId,
                PageRequest.of(Math.max(0, page), Math.clamp(size, 1, 100))), InventoryAdminService::movementRow);
    }

    @Transactional
    public InventoryRow adjust(AdjustmentRequest r) {
        VariantSnapshot v = requireStocked(r.variantId());
        InventoryBalance b = ledger.lock(Map.of(v.variantId(), v.productId())).get(v.variantId());
        if (!b.isTracked()) {
            throw new BusinessRuleException("VARIANT_NOT_TRACKED", "Turn on stock tracking for this variant first.");
        }
        if (r.reason() == AdjustmentReason.OTHER && blank(r.note())) {
            throw new BusinessRuleException("ADJUSTMENT_NOTE_REQUIRED", "Add a note that explains the adjustment.");
        }
        StockMovement m = ledger.adjust(b, r.quantityChange(), r.reason(), strip(r.reference()), strip(r.note()),
                r.unitCost());
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("variantId", v.variantId());
        details.put("quantityChange", r.quantityChange());
        details.put("reason", r.reason().name());
        details.put("onHandAfter", m.getOnHandAfter());
        audit.record("INVENTORY_ADJUSTED", "INVENTORY_VARIANT", v.variantId(), details);
        return row(v, b);
    }

    @Transactional
    public InventoryRow updateSettings(long variantId, SettingsRequest r) {
        VariantSnapshot v = requireStocked(variantId);
        InventoryBalance b = ledger.lock(Map.of(v.variantId(), v.productId())).get(v.variantId());
        ledger.updateSettings(b, r.lowStockThreshold(), r.tracked() == null ? b.isTracked() : r.tracked());
        balances.saveAndFlush(b);
        audit.record("INVENTORY_SETTINGS_CHANGED", "INVENTORY_VARIANT", variantId,
                Map.of("lowStockThreshold", b.getLowStockThreshold(), "tracked", b.isTracked()));
        return row(v, b);
    }

    /** Every stock-trackable catalog variant plus any variant that still has stock (e.g. archived products). */
    private List<InventoryRow> allRows() {
        Map<Long, InventoryBalance> byVariant = balances.findAll().stream()
                .collect(Collectors.toMap(InventoryBalance::getVariantId, Function.identity()));
        List<VariantSnapshot> variants = new ArrayList<>(catalog.findStockTrackableVariants());
        Set<Long> listed = variants.stream().map(VariantSnapshot::variantId).collect(Collectors.toSet());
        List<Long> extra = byVariant.values().stream()
                .filter(b -> !listed.contains(b.getVariantId()) && b.getOnHandQuantity() > 0)
                .map(InventoryBalance::getVariantId).toList();
        variants.addAll(catalog.findVariants(extra));
        return variants.stream().map(v -> row(v, byVariant.get(v.variantId()))).toList();
    }

    private InventoryRow row(VariantSnapshot v, InventoryBalance b) {
        int onHand = b == null ? 0 : b.getOnHandQuantity();
        int reserved = b == null ? 0 : b.getReservedQuantity();
        int threshold = b == null ? ledger.defaultThreshold() : b.getLowStockThreshold();
        boolean tracked = b == null || b.isTracked();
        return new InventoryRow(v.variantId(), v.productId(), v.productName(), v.productSlug(), v.variantLabel(),
                v.sku(), v.categoryId(), v.categoryName(), v.sellable(), onHand, reserved,
                onHand - reserved, threshold, tracked, StockStatusRules.status(tracked, onHand, reserved, threshold),
                onHand > 0 && onHand == reserved, b == null ? null : b.getAverageUnitCost(),
                b == null ? null : b.getVersion());
    }

    private static boolean matches(InventoryRow r, Filter f) {
        if (f.categoryId() != null && !f.categoryId().equals(r.categoryId())) {
            return false;
        }
        if (f.productId() != null && !f.productId().equals(r.productId())) {
            return false;
        }
        if (f.status() != null && f.status() != r.stockStatus()) {
            return false;
        }
        if (!blank(f.q())) {
            String q = f.q().strip().toLowerCase(Locale.ROOT);
            return contains(r.productName(), q) || contains(r.variantLabel(), q) || contains(r.sku(), q);
        }
        return true;
    }

    private static boolean contains(String value, String q) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(q);
    }

    private VariantSnapshot requireVariant(long variantId) {
        return catalog.findVariant(variantId).orElseThrow(
                () -> new ResourceNotFoundException("Product variant", variantId));
    }

    private VariantSnapshot requireStocked(long variantId) {
        VariantSnapshot v = requireVariant(variantId);
        if (v.fulfilmentType() != FulfilmentType.STOCKED) {
            throw new BusinessRuleException("VARIANT_NOT_STOCKED",
                    "Made-to-order products are not tracked in inventory.");
        }
        return v;
    }

    static MovementRow movementRow(StockMovement m) {
        return new MovementRow(m.getId(), m.getType().name(), m.getOnHandChange(), m.getReservedChange(),
                m.getOnHandAfter(), m.getReservedAfter(), m.getReason() == null ? null : m.getReason().name(),
                m.getNote(), m.getReferenceType(), m.getReferenceId(), m.getUnitCost(), m.getAverageCostAfter(),
                m.getCreatedAt(), m.getCreatedBy());
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String strip(String s) {
        return blank(s) ? null : s.strip();
    }
}
