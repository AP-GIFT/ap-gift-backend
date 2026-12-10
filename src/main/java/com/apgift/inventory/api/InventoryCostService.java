package com.apgift.inventory.api;

import com.apgift.inventory.purchase.Purchase;
import com.apgift.inventory.purchase.PurchaseRepository;
import com.apgift.inventory.purchase.ReceivingStatus;
import com.apgift.inventory.stock.InventoryBalance;
import com.apgift.inventory.stock.InventoryBalanceRepository;
import com.apgift.inventory.stock.InventoryReservationRepository;
import com.apgift.inventory.stock.ReservationStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Acquisition cost data for Module 7 (finance), which alone calculates order costing and profit.
 * Costing method: moving weighted average (adopted working method). Issued costs are snapshots taken at
 * the moment of issue and never change afterwards.
 */
@Service
public class InventoryCostService {

    private final InventoryBalanceRepository balances;
    private final InventoryReservationRepository reservations;
    private final PurchaseRepository purchases;

    public InventoryCostService(InventoryBalanceRepository balances, InventoryReservationRepository reservations,
            PurchaseRepository purchases) {
        this.balances = balances;
        this.reservations = reservations;
        this.purchases = purchases;
    }

    /** Units issued for a reference with the unit cost snapshot (null when no cost was ever recorded). */
    public record IssuedCost(long variantId, int quantity, BigDecimal unitCost, BigDecimal totalCost) {
    }

    /** One purchase as a supplier payable for Module 7. */
    public record PurchaseCost(Long purchaseId, String reference, Long supplierId, String supplierName,
            LocalDate purchaseDate, BigDecimal totalCost, ReceivingStatus receivingStatus) {
    }

    /** Current moving-average unit cost per variant; variants without a known cost are left out. */
    @Transactional(readOnly = true)
    public Map<Long, BigDecimal> currentAverageCosts(Collection<Long> variantIds) {
        Map<Long, BigDecimal> result = new HashMap<>();
        if (variantIds == null || variantIds.isEmpty()) {
            return result;
        }
        for (InventoryBalance b : balances.findByVariantIdIn(variantIds)) {
            if (b.getAverageUnitCost() != null) {
                result.put(b.getVariantId(), b.getAverageUnitCost());
            }
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<IssuedCost> issuedCosts(String referenceType, String referenceId) {
        return reservations.findByReferenceTypeAndReferenceIdOrderByVariantId(referenceType, referenceId).stream()
                .filter(r -> r.getStatus() == ReservationStatus.ISSUED)
                .map(r -> new IssuedCost(r.getVariantId(), r.getQuantity(), r.getIssuedUnitCost(),
                        r.getIssuedUnitCost() == null ? null
                                : r.getIssuedUnitCost().multiply(BigDecimal.valueOf(r.getQuantity()))))
                .toList();
    }

    /** issuedCosts for many references in one query, keyed by reference id (references with none are left out). */
    @Transactional(readOnly = true)
    public Map<String, List<IssuedCost>> issuedCosts(String referenceType, Collection<String> referenceIds) {
        Map<String, List<IssuedCost>> result = new HashMap<>();
        if (referenceIds == null || referenceIds.isEmpty()) {
            return result;
        }
        reservations.findByReferenceTypeAndReferenceIdInOrderByVariantId(referenceType, referenceIds).stream()
                .filter(r -> r.getStatus() == ReservationStatus.ISSUED)
                .forEach(r -> result.computeIfAbsent(r.getReferenceId(), k -> new java.util.ArrayList<>())
                        .add(new IssuedCost(r.getVariantId(), r.getQuantity(), r.getIssuedUnitCost(),
                                r.getIssuedUnitCost() == null ? null
                                        : r.getIssuedUnitCost().multiply(BigDecimal.valueOf(r.getQuantity())))));
        return result;
    }

    /** Purchases dated within the inclusive range (cancelled ones included, flagged by status). */
    @Transactional(readOnly = true)
    public List<PurchaseCost> purchaseCosts(LocalDate from, LocalDate to) {
        return purchases.findInRange(from, to).stream().map(InventoryCostService::cost).toList();
    }

    @Transactional(readOnly = true)
    public java.util.Optional<PurchaseCost> purchaseCost(long purchaseId) {
        return purchases.findById(purchaseId).map(InventoryCostService::cost);
    }

    private static PurchaseCost cost(Purchase p) {
        return new PurchaseCost(p.getId(), p.getReference(), p.getSupplier().getId(), p.getSupplier().getName(),
                p.getPurchaseDate(), p.getTotalCost(), p.getReceivingStatus());
    }
}
