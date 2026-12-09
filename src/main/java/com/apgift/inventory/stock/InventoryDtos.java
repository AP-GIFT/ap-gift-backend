package com.apgift.inventory.stock;

import com.apgift.catalog.integration.StockStatus;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;

/** Request and response bodies of the inventory endpoints. */
public final class InventoryDtos {

    private InventoryDtos() {
    }

    /** One row of the A07 inventory table. */
    public record InventoryRow(Long variantId, Long productId, String productName, String productSlug,
            String variantLabel, String sku, Long categoryId, String categoryName, boolean sellable,
            int onHandQuantity, int reservedQuantity, int availableQuantity, int lowStockThreshold, boolean tracked,
            StockStatus stockStatus, boolean fullyReserved, BigDecimal averageUnitCost, Long version) {
    }

    public record InventorySummary(long trackedProducts, long trackedVariants, long availableUnits,
            long reservedUnits, long lowStockProducts, long lowStockVariants, long outOfStockProducts,
            long outOfStockVariants) {
    }

    public record MovementRow(Long id, String type, int onHandChange, int reservedChange, int onHandAfter,
            int reservedAfter, String reason, String note, String referenceType, String referenceId,
            BigDecimal unitCost, BigDecimal averageCostAfter, Instant createdAt, String createdBy) {
    }

    public record AdjustmentRequest(
            @NotNull Long variantId,
            @NotNull @Min(-100000) @Max(100000) Integer quantityChange,
            @NotNull AdjustmentReason reason,
            @Size(max = 60) String reference,
            @Size(max = 500) String note,
            @DecimalMin("0.00") @DecimalMax("9999999999.99") @Digits(integer = 10, fraction = 2) BigDecimal unitCost) {
    }

    public record SettingsRequest(
            @NotNull @Min(0) @Max(100000) Integer lowStockThreshold,
            Boolean tracked) {
    }
}
