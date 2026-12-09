package com.apgift.inventory.integration;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;

/**
 * Contract for Module 7 (finance), the owner of supplier payments. Module 7 provides one bean; inventory only
 * displays these figures and never records or calculates payments. Without the bean the purchase and supplier
 * screens show payment information as "not connected" (null), never as zero.
 */
public interface SupplierPaymentInfoProvider {

    /** Payment state per purchase id. Missing ids mean "no payment information". */
    Map<Long, PurchasePayment> forPurchases(Collection<Long> purchaseIds);

    /** Outstanding balance per supplier id. */
    Map<Long, BigDecimal> outstandingBySupplier(Collection<Long> supplierIds);

    /** Outstanding supplier payments across all suppliers. */
    BigDecimal totalOutstanding();

    /**
     * @param status e.g. NOT_PAID, PARTIALLY_PAID, PAID, NOT_APPLICABLE (Module 7 decides the values)
     */
    record PurchasePayment(String status, BigDecimal paidAmount, BigDecimal outstandingAmount) {
    }
}
