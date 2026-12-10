package com.apgift.finance.payable;

import com.apgift.common.util.Money;
import com.apgift.finance.payable.PayableService.Payable;
import com.apgift.inventory.integration.SupplierPaymentInfoProvider;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Module 7's implementation of the Module 6 contract: purchase and supplier payment figures for the purchase and
 * supplier screens (A08). Inventory only displays these values.
 */
@Component
public class SupplierPaymentInfo implements SupplierPaymentInfoProvider {

    private final PayableService payables;

    public SupplierPaymentInfo(PayableService payables) {
        this.payables = payables;
    }

    @Override
    public Map<Long, PurchasePayment> forPurchases(Collection<Long> purchaseIds) {
        Map<Long, PurchasePayment> result = new HashMap<>();
        payables.forPurchases(purchaseIds).forEach((id, p) -> result.put(id,
                new PurchasePayment(p.status(), p.paid(), p.outstanding())));
        return result;
    }

    @Override
    public Map<Long, BigDecimal> outstandingBySupplier(Collection<Long> supplierIds) {
        Map<Long, BigDecimal> result = payables.allSupplierPayables().stream()
                .filter(p -> supplierIds.contains(p.payeeId()))
                .collect(Collectors.groupingBy(Payable::payeeId, Collectors.reducing(Money.of(BigDecimal.ZERO),
                        Payable::outstanding, BigDecimal::add)));
        supplierIds.forEach(id -> result.putIfAbsent(id, Money.of(BigDecimal.ZERO)));
        return result;
    }

    @Override
    public BigDecimal totalOutstanding() {
        return Money.of(payables.allSupplierPayables().stream().map(Payable::outstanding)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }
}
