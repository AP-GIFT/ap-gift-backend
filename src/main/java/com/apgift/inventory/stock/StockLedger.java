package com.apgift.inventory.stock;

import com.apgift.common.exception.BusinessRuleException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.AuditorAware;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only code that changes stock quantities. Every method must run inside a transaction, works on balances
 * locked with {@link #lock}, writes one {@link StockMovement} per change and relies on database checks
 * (on hand >= reserved >= 0) as a last line of defence against negative stock.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class StockLedger {

    private final InventoryBalanceRepository balances;
    private final StockMovementRepository movements;
    private final InventoryReservationRepository reservations;
    private final AuditorAware<String> auditor;
    private final Clock clock;
    private final int defaultThreshold;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    public StockLedger(InventoryBalanceRepository balances, StockMovementRepository movements,
            InventoryReservationRepository reservations, AuditorAware<String> auditor, Clock clock,
            @Value("${app.inventory.default-low-stock-threshold:3}") int defaultThreshold) {
        this.balances = balances;
        this.movements = movements;
        this.reservations = reservations;
        this.auditor = auditor;
        this.clock = clock;
        this.defaultThreshold = defaultThreshold;
    }

    /**
     * Row locks in variant id order (no deadlocks between concurrent callers). Each row is refreshed with the lock,
     * so a balance read earlier in the same transaction (for example by the checkout availability check) never stays
     * stale in the persistence context.
     */
    private java.util.List<InventoryBalance> lockRows(Collection<Long> variantIds) {
        java.util.List<InventoryBalance> rows = new java.util.ArrayList<>();
        for (Long id : balances.idsByVariantIds(variantIds)) {
            InventoryBalance b = entityManager.find(InventoryBalance.class, id);
            entityManager.refresh(b, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
            rows.add(b);
        }
        return rows;
    }

    public int defaultThreshold() {
        return defaultThreshold;
    }

    /**
     * Creates missing balance rows and locks all of them (variant id order). Key = variant id, value = product id.
     * Returns the locked balances keyed by variant id.
     */
    public Map<Long, InventoryBalance> lock(Map<Long, Long> variantProducts) {
        String actor = actor();
        variantProducts.forEach((variantId, productId) ->
                balances.insertIfMissing(variantId, productId, defaultThreshold, actor));
        Map<Long, InventoryBalance> locked = new LinkedHashMap<>();
        for (InventoryBalance b : lockRows(variantProducts.keySet())) {
            Long productId = variantProducts.get(b.getVariantId());
            if (productId != null && !productId.equals(b.getProductId())) {
                b.setProductId(productId);
            }
            locked.put(b.getVariantId(), b);
        }
        return locked;
    }

    /** Locks existing balances only (no creation). */
    public Map<Long, InventoryBalance> lockExisting(Collection<Long> variantIds) {
        Map<Long, InventoryBalance> locked = new LinkedHashMap<>();
        lockRows(variantIds).forEach(b -> locked.put(b.getVariantId(), b));
        return locked;
    }

    /** Accepted purchase units: on hand + quantity, weighted average updated with the unit cost. */
    public StockMovement receive(InventoryBalance b, int quantity, BigDecimal unitCost, String referenceType,
            String referenceId, String note) {
        requirePositive(quantity);
        b.setAverageUnitCost(WeightedAverageCost.afterIncrease(b.getOnHandQuantity(), b.getAverageUnitCost(),
                quantity, unitCost));
        b.changeQuantities(quantity, 0);
        return record(b, MovementType.RECEIPT, quantity, 0, null, note, referenceType, referenceId, unitCost);
    }

    /**
     * Manual adjustment. A decrease may never touch reserved units: on hand must stay >= reserved, so existing
     * reservations of confirmed orders stay valid.
     */
    public StockMovement adjust(InventoryBalance b, int quantityChange, AdjustmentReason reason, String reference,
            String note, BigDecimal unitCost) {
        if (quantityChange == 0) {
            throw new BusinessRuleException("INVALID_ADJUSTMENT", "The quantity change cannot be zero.");
        }
        if (!reason.allows(quantityChange)) {
            throw new BusinessRuleException("INVALID_ADJUSTMENT_REASON",
                    "This reason cannot be used to " + (quantityChange > 0 ? "increase" : "decrease") + " stock.");
        }
        if (quantityChange < 0 && b.available() + quantityChange < 0) {
            throw new BusinessRuleException("ADJUSTMENT_BELOW_RESERVED", "Only " + Math.max(0, b.available())
                    + " unit(s) are not reserved for confirmed orders. Reserved stock cannot be adjusted away.");
        }
        BigDecimal cost = quantityChange > 0 ? unitCost : null;
        if (quantityChange > 0) {
            b.setAverageUnitCost(WeightedAverageCost.afterIncrease(b.getOnHandQuantity(), b.getAverageUnitCost(),
                    quantityChange, cost));
        }
        b.changeQuantities(quantityChange, 0);
        return record(b, quantityChange > 0 ? MovementType.ADJUSTMENT_IN : MovementType.ADJUSTMENT_OUT,
                quantityChange, 0, reason, note, reference == null ? null : "MANUAL", reference, cost);
    }

    /** Holds units for a reference; caller has already checked availability on the locked balance. */
    public InventoryReservation reserve(InventoryBalance b, int quantity, String referenceType, String referenceId) {
        requirePositive(quantity);
        if (b.available() < quantity) {
            throw new BusinessRuleException("STOCK_UNAVAILABLE", "Not enough stock is available.");
        }
        b.changeQuantities(0, quantity);
        record(b, MovementType.RESERVATION, 0, quantity, null, null, referenceType, referenceId, null);
        return reservations.save(new InventoryReservation(b, quantity, referenceType, referenceId, now(), actor()));
    }

    public void release(InventoryBalance b, InventoryReservation r, String reason) {
        b.changeQuantities(0, -r.getQuantity());
        r.release(now(), reason);
        record(b, MovementType.RELEASE, 0, -r.getQuantity(), null, reason, r.getReferenceType(), r.getReferenceId(),
                null);
    }

    /** Fulfilment: on hand and reserved both drop by the reserved quantity; the current average is the cost. */
    public void issue(InventoryBalance b, InventoryReservation r) {
        BigDecimal cost = b.getAverageUnitCost();
        b.changeQuantities(-r.getQuantity(), -r.getQuantity());
        r.issue(now(), cost);
        record(b, MovementType.ISSUE, -r.getQuantity(), -r.getQuantity(), null, null, r.getReferenceType(),
                r.getReferenceId(), cost);
    }

    public void updateSettings(InventoryBalance b, int threshold, boolean tracked) {
        if (!tracked && b.getReservedQuantity() > 0) {
            throw new BusinessRuleException("VARIANT_HAS_RESERVATIONS",
                    "Stock tracking cannot be turned off while units are reserved for confirmed orders.");
        }
        b.updateSettings(threshold, tracked);
    }

    private StockMovement record(InventoryBalance b, MovementType type, int onHandChange, int reservedChange,
            AdjustmentReason reason, String note, String referenceType, String referenceId, BigDecimal unitCost) {
        balances.saveAndFlush(b);
        return movements.save(new StockMovement(b, type, onHandChange, reservedChange, reason, note, referenceType,
                referenceId, unitCost, now(), actor()));
    }

    private static void requirePositive(int quantity) {
        if (quantity <= 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", "Quantity must be greater than zero.");
        }
    }

    private Instant now() {
        return Instant.now(clock);
    }

    private String actor() {
        return auditor.getCurrentAuditor().orElse("system");
    }
}
