package com.apgift.catalog.product;

import com.apgift.catalog.integration.StockAvailability;
import com.apgift.catalog.integration.StockAvailabilityProvider;
import com.apgift.catalog.product.ProductDtos.AdminStock;
import com.apgift.catalog.product.ProductDtos.AvailabilityStatus;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Turns Module 6 stock data into catalog availability. Never invents stock: without an inventory
 * provider (or if it fails) stocked products are UNKNOWN.
 */
@Component
public class AvailabilityResolver {

    private static final Logger log = LoggerFactory.getLogger(AvailabilityResolver.class);

    private final ObjectProvider<StockAvailabilityProvider> provider;

    public AvailabilityResolver(ObjectProvider<StockAvailabilityProvider> provider) {
        this.provider = provider;
    }

    public boolean inventoryConnected() {
        return provider.getIfAvailable() != null;
    }

    /** Stock for the active variants of stocked products, keyed by variant id. Empty when not connected. */
    public Map<Long, StockAvailability> lookup(Collection<Product> products) {
        StockAvailabilityProvider source = provider.getIfAvailable();
        if (source == null) {
            return Map.of();
        }
        List<Long> ids = products.stream().filter(p -> p.getFulfilmentType() == FulfilmentType.STOCKED)
                .flatMap(p -> p.activeVariants().stream()).map(ProductVariant::getId).toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        try {
            Map<Long, StockAvailability> result = source.availabilityOf(ids);
            return result == null ? Map.of() : result;
        } catch (RuntimeException ex) {
            log.warn("Inventory availability lookup failed; showing UNKNOWN", ex);
            return Map.of();
        }
    }

    public AvailabilityStatus variantStatus(Product product, ProductVariant variant, Map<Long, StockAvailability> stock) {
        if (product.getFulfilmentType() == FulfilmentType.MADE_TO_ORDER) {
            return AvailabilityStatus.MADE_TO_ORDER;
        }
        StockAvailability s = stock.get(variant.getId());
        return s == null || s.status() == null ? AvailabilityStatus.UNKNOWN : AvailabilityStatus.valueOf(s.status().name());
    }

    /** Best availability over the product's active variants. */
    public AvailabilityStatus productStatus(Product product, Map<Long, StockAvailability> stock) {
        if (product.getFulfilmentType() == FulfilmentType.MADE_TO_ORDER) {
            return AvailabilityStatus.MADE_TO_ORDER;
        }
        List<AvailabilityStatus> statuses = product.activeVariants().stream()
                .map(v -> variantStatus(product, v, stock)).toList();
        for (AvailabilityStatus preferred : List.of(AvailabilityStatus.IN_STOCK, AvailabilityStatus.LOW_STOCK,
                AvailabilityStatus.NOT_TRACKED, AvailabilityStatus.UNKNOWN)) {
            if (statuses.contains(preferred)) {
                return preferred;
            }
        }
        return statuses.isEmpty() ? AvailabilityStatus.UNKNOWN : AvailabilityStatus.OUT_OF_STOCK;
    }

    public AdminStock variantStock(Product product, ProductVariant variant, Map<Long, StockAvailability> stock) {
        StockAvailability s = stock.get(variant.getId());
        return new AdminStock(variantStatus(product, variant, stock), s == null ? null : s.availableQuantity());
    }

    /** Product status plus the summed available quantity when every active variant reports one. */
    public AdminStock productStock(Product product, Map<Long, StockAvailability> stock) {
        AvailabilityStatus status = productStatus(product, stock);
        Integer total = null;
        if (product.getFulfilmentType() == FulfilmentType.STOCKED && !product.activeVariants().isEmpty()) {
            int sum = 0;
            for (ProductVariant v : product.activeVariants()) {
                StockAvailability s = stock.get(v.getId());
                if (s == null || s.availableQuantity() == null) {
                    return new AdminStock(status, null);
                }
                sum += s.availableQuantity();
            }
            total = sum;
        }
        return new AdminStock(status, total);
    }
}
