package com.apgift.inventory.purchase;

import com.apgift.common.util.Money;
import java.math.BigDecimal;
import java.util.Collection;

/** Purchase cost arithmetic (exact decimals, LKR, 2 places). */
public final class PurchaseCosts {

    private PurchaseCosts() {
    }

    public static BigDecimal lineTotal(int quantity, BigDecimal unitCost) {
        return Money.of(unitCost.multiply(BigDecimal.valueOf(quantity)));
    }

    public static BigDecimal total(Collection<PurchaseItem> items) {
        return Money.of(items.stream().map(PurchaseItem::getLineTotal).reduce(BigDecimal.ZERO, BigDecimal::add));
    }
}
