package com.apgift.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import com.apgift.catalog.integration.StockStatus;
import com.apgift.inventory.purchase.PurchaseCosts;
import com.apgift.inventory.stock.AdjustmentReason;
import com.apgift.inventory.stock.StockStatusRules;
import com.apgift.inventory.stock.WeightedAverageCost;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class StockRulesTest {

    @Test
    void availableStockDrivesStatus() {
        assertThat(StockStatusRules.status(true, 15, 4, 3)).isEqualTo(StockStatus.IN_STOCK);
        assertThat(StockStatusRules.status(true, 6, 4, 3)).isEqualTo(StockStatus.LOW_STOCK);
        assertThat(StockStatusRules.status(true, 3, 3, 2)).isEqualTo(StockStatus.OUT_OF_STOCK);
        assertThat(StockStatusRules.status(true, 0, 0, 3)).isEqualTo(StockStatus.OUT_OF_STOCK);
        assertThat(StockStatusRules.status(false, 0, 0, 3)).isEqualTo(StockStatus.NOT_TRACKED);
    }

    @Test
    void movingWeightedAverageCost() {
        assertThat(WeightedAverageCost.afterIncrease(0, null, 5, new BigDecimal("100"))).isEqualByComparingTo("100.00");
        assertThat(WeightedAverageCost.afterIncrease(10, new BigDecimal("1000.00"), 6, new BigDecimal("1300.00")))
                .isEqualByComparingTo("1112.50");
        assertThat(WeightedAverageCost.afterIncrease(3, new BigDecimal("10.00"), 2, null)).isEqualByComparingTo("10.00");
        assertThat(WeightedAverageCost.afterIncrease(1, new BigDecimal("10.00"), 2, new BigDecimal("10.01")))
                .isEqualByComparingTo("10.01");
    }

    @Test
    void adjustmentReasonsMatchDirection() {
        assertThat(AdjustmentReason.DAMAGED.allows(-1)).isTrue();
        assertThat(AdjustmentReason.DAMAGED.allows(1)).isFalse();
        assertThat(AdjustmentReason.OPENING_STOCK.allows(-1)).isFalse();
        assertThat(AdjustmentReason.COUNT_CORRECTION.allows(1)).isTrue();
        assertThat(PurchaseCosts.lineTotal(3, new BigDecimal("1250.50"))).isEqualByComparingTo("3751.50");
    }
}
