package com.apgift.inventory.integration;

import com.apgift.catalog.integration.StockAvailability;
import com.apgift.catalog.integration.StockAvailabilityProvider;
import com.apgift.catalog.integration.StockStatus;
import com.apgift.inventory.stock.InventoryBalance;
import com.apgift.inventory.stock.InventoryBalanceRepository;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Real Module 6 stock for the catalog (Module 2). The catalog asks only for variants of STOCKED products, so a
 * variant without a balance row has never received stock and is reported as OUT_OF_STOCK with 0 units.
 */
@Component
public class CatalogStockProvider implements StockAvailabilityProvider {

    private final InventoryBalanceRepository balances;

    public CatalogStockProvider(InventoryBalanceRepository balances) {
        this.balances = balances;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, StockAvailability> availabilityOf(Collection<Long> variantIds) {
        Map<Long, StockAvailability> result = new HashMap<>();
        if (variantIds == null || variantIds.isEmpty()) {
            return result;
        }
        variantIds.forEach(id -> result.put(id, new StockAvailability(StockStatus.OUT_OF_STOCK, 0)));
        for (InventoryBalance b : balances.findByVariantIdIn(variantIds)) {
            result.put(b.getVariantId(), b.isTracked() ? new StockAvailability(b.status(), b.available())
                    : new StockAvailability(StockStatus.NOT_TRACKED, null));
        }
        return result;
    }
}
