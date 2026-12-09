package com.apgift.inventory.stock;

import com.apgift.common.util.Money;
import java.math.BigDecimal;

/**
 * Moving weighted-average acquisition cost (adopted working method; see the project DECISIONS.md). New average = (units on hand x current average + received units x unit cost)
 * / (units on hand + received units). Issues and decreases do not change the average. When no average exists
 * yet (stock entered without a cost), the received unit cost becomes the average.
 */
public final class WeightedAverageCost {

    private WeightedAverageCost() {
    }

    public static BigDecimal afterIncrease(int onHandBefore, BigDecimal averageBefore, int quantity,
            BigDecimal unitCost) {
        if (unitCost == null) {
            return averageBefore;
        }
        if (averageBefore == null || onHandBefore <= 0) {
            return Money.of(unitCost);
        }
        BigDecimal value = averageBefore.multiply(BigDecimal.valueOf(onHandBefore))
                .add(unitCost.multiply(BigDecimal.valueOf(quantity)));
        return value.divide(BigDecimal.valueOf((long) onHandBefore + quantity), Money.SCALE, Money.ROUNDING);
    }
}
