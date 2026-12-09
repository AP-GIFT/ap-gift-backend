package com.apgift.inventory.integration;

import com.apgift.catalog.dashboard.DashboardData.InventorySummary;
import com.apgift.catalog.dashboard.DashboardData.LowStockItem;
import com.apgift.catalog.dashboard.DashboardSources;
import com.apgift.inventory.stock.InventoryAdminService;
import org.springframework.stereotype.Component;

/** Low-stock section of the owner dashboard (A02): low-stock and out-of-stock tracked variants. */
@Component
public class InventoryDashboardSource implements DashboardSources.Inventory {

    private final InventoryAdminService inventory;

    public InventoryDashboardSource(InventoryAdminService inventory) {
        this.inventory = inventory;
    }

    @Override
    public InventorySummary lowStock(int limit) {
        var summary = inventory.summary();
        var items = inventory.lowStock(limit).stream().map(r -> new LowStockItem(r.productId(), r.variantId(),
                r.productName(), r.variantLabel(), r.availableQuantity(), r.lowStockThreshold())).toList();
        return new InventorySummary(summary.lowStockVariants() + summary.outOfStockVariants(), items);
    }
}
