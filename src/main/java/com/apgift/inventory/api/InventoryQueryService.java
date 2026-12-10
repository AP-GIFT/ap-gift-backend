package com.apgift.inventory.api;

import com.apgift.catalog.integration.StockStatus;
import com.apgift.inventory.purchase.PurchaseDtos.PurchaseSummary;
import com.apgift.inventory.purchase.PurchaseService;
import com.apgift.inventory.stock.InventoryAdminService;
import com.apgift.inventory.stock.InventoryBalance;
import com.apgift.inventory.stock.InventoryBalanceRepository;
import com.apgift.inventory.stock.InventoryDtos.InventoryRow;
import com.apgift.inventory.stock.InventoryDtos.InventorySummary;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only Module 6 API for other modules: stock availability (Members 4 and 5), inventory and purchase
 * summaries (Member 8 reports, owner dashboard). Figures are authoritative; callers must not recalculate them.
 */
@Service
public class InventoryQueryService {

    private final InventoryBalanceRepository balances;
    private final InventoryAdminService inventory;
    private final PurchaseService purchases;
    private final com.apgift.inventory.stock.StockMovementRepository movements;

    public InventoryQueryService(InventoryBalanceRepository balances, InventoryAdminService inventory,
            PurchaseService purchases, com.apgift.inventory.stock.StockMovementRepository movements) {
        this.movements = movements;
        this.balances = balances;
        this.inventory = inventory;
        this.purchases = purchases;
    }

    /** Stock of one variant. available = onHand - reserved. A variant without stock records has 0 units. */
    public record VariantStock(long variantId, int onHand, int reserved, int available, int lowStockThreshold,
            boolean tracked, StockStatus status) {
    }

    @Transactional(readOnly = true)
    public Map<Long, VariantStock> stockOf(Collection<Long> variantIds) {
        Map<Long, VariantStock> result = new HashMap<>();
        if (variantIds == null || variantIds.isEmpty()) {
            return result;
        }
        for (InventoryBalance b : balances.findByVariantIdIn(variantIds)) {
            result.put(b.getVariantId(), new VariantStock(b.getVariantId(), b.getOnHandQuantity(),
                    b.getReservedQuantity(), b.available(), b.getLowStockThreshold(), b.isTracked(), b.status()));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public InventorySummary inventorySummary() {
        return inventory.summary();
    }

    /** Low-stock and out-of-stock tracked variants (for reports). */
    @Transactional(readOnly = true)
    public List<InventoryRow> lowStock(int limit) {
        return inventory.lowStock(limit);
    }

    /** Every inventory row (tracked and untracked variants), for Module 8 reports and exports. */
    @Transactional(readOnly = true)
    public List<InventoryRow> allStock() {
        java.util.ArrayList<InventoryRow> rows = new java.util.ArrayList<>();
        var filter = new InventoryAdminService.Filter(null, null, null, null);
        for (int page = 0; ; page++) {
            var result = inventory.list(filter, page, 100);
            rows.addAll(result.content());
            if (page + 1 >= result.totalPages()) {
                return rows;
            }
        }
    }

    /** Stock movement totals of one type in a period (Module 8 inventory report). */
    public record MovementTotal(String type, long movements, long onHandChange, long reservedChange) {
    }

    @Transactional(readOnly = true)
    public List<MovementTotal> movementTotals(java.time.Instant from, java.time.Instant to) {
        return movements.totalsByType(from, to).stream().map(r -> new MovementTotal(r[0].toString(),
                ((Number) r[1]).longValue(), ((Number) r[2]).longValue(), ((Number) r[3]).longValue())).toList();
    }

    @Transactional(readOnly = true)
    public PurchaseSummary purchaseSummary() {
        return purchases.summary();
    }
}
