package com.apgift.inventory.api;

import com.apgift.catalog.api.CatalogLookupService;
import com.apgift.catalog.api.CatalogLookupService.VariantSnapshot;
import com.apgift.catalog.product.FulfilmentType;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.inventory.stock.InventoryBalance;
import com.apgift.inventory.stock.InventoryReservation;
import com.apgift.inventory.stock.InventoryReservationRepository;
import com.apgift.inventory.stock.ReservationStatus;
import com.apgift.inventory.stock.StockLedger;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Public Java API of Module 6 for stock reservation, release and issue. Called by Module 4 (orders) inside its
 * own transaction (for example while confirming an order); never call the inventory repositories directly.
 *
 * <ul>
 *   <li>{@link #reserve}: all-or-nothing. Throws 422 STOCK_UNAVAILABLE (nothing reserved) when any line cannot be
 *       covered. Only confirmed orders may reserve; unconfirmed custom requests must not call this. Repeating the
 *       same call for the same reference returns the existing reservation (idempotent).</li>
 *   <li>{@link #release}: cancellation or change; releases every ACTIVE reservation of the reference. Idempotent.</li>
 *   <li>{@link #issue}: fulfilment; reduces on hand and reserved exactly once per reservation. Repeating it is a
 *       no-op that reports {@code alreadyIssued}.</li>
 * </ul>
 * Variants of MADE_TO_ORDER products and variants whose tracking is switched off are skipped (reported with
 * {@code tracked = false}).
 */
@Service
public class InventoryReservationService {

    private static final Pattern REFERENCE_TYPE = Pattern.compile("[A-Z][A-Z_]{1,29}");

    private final StockLedger ledger;
    private final InventoryReservationRepository reservations;
    private final CatalogLookupService catalog;

    public InventoryReservationService(StockLedger ledger, InventoryReservationRepository reservations,
            CatalogLookupService catalog) {
        this.ledger = ledger;
        this.reservations = reservations;
        this.catalog = catalog;
    }

    /** One requested line. The same variant may appear more than once; quantities are added up. */
    public record StockLine(long variantId, int quantity) {
    }

    public record ReservedLine(long variantId, int quantity, boolean tracked) {
    }

    public record ReservationResult(String referenceType, String referenceId, List<ReservedLine> lines,
            boolean alreadyReserved) {
    }

    public record IssuedLine(long variantId, int quantity, BigDecimal unitCost) {
    }

    public record IssueResult(String referenceType, String referenceId, List<IssuedLine> issued,
            boolean alreadyIssued) {
    }

    /** A line that could not be covered, used in the STOCK_UNAVAILABLE message. */
    public record Shortage(long variantId, int requested, int available) {
    }

    @Transactional
    public ReservationResult reserve(String referenceType, String referenceId, Collection<StockLine> lines) {
        validateReference(referenceType, referenceId);
        if (lines == null || lines.isEmpty()) {
            throw new BusinessRuleException("INVALID_RESERVATION", "At least one item is required.");
        }
        Map<Long, Integer> wanted = new TreeMap<>();
        for (StockLine line : lines) {
            if (line.quantity() <= 0) {
                throw new BusinessRuleException("INVALID_QUANTITY", "Quantity must be greater than zero.");
            }
            wanted.merge(line.variantId(), line.quantity(), Math::addExact);
        }

        List<InventoryReservation> existing = reservations.lockByReference(referenceType, referenceId);
        if (!existing.isEmpty()) {
            return replay(referenceType, referenceId, wanted, existing);
        }

        Map<Long, VariantSnapshot> variants = catalog.findVariants(wanted.keySet()).stream()
                .collect(Collectors.toMap(VariantSnapshot::variantId, Function.identity()));
        Map<Long, Long> stocked = new TreeMap<>();
        for (Long variantId : wanted.keySet()) {
            VariantSnapshot v = variants.get(variantId);
            if (v == null) {
                throw new BusinessRuleException("PRODUCT_NOT_AVAILABLE", "This product is no longer available.");
            }
            if (v.fulfilmentType() == FulfilmentType.STOCKED) {
                stocked.put(variantId, v.productId());
            }
        }
        Map<Long, InventoryBalance> locked = stocked.isEmpty() ? Map.of() : ledger.lock(stocked);

        List<Shortage> shortages = new ArrayList<>();
        for (var e : stocked.entrySet()) {
            InventoryBalance b = locked.get(e.getKey());
            int qty = wanted.get(e.getKey());
            if (b.isTracked() && b.available() < qty) {
                shortages.add(new Shortage(e.getKey(), qty, Math.max(0, b.available())));
            }
        }
        if (!shortages.isEmpty()) {
            throw new StockUnavailableException(shortages);
        }

        List<ReservedLine> result = new ArrayList<>();
        for (var e : wanted.entrySet()) {
            InventoryBalance b = locked.get(e.getKey());
            if (b != null && b.isTracked()) {
                ledger.reserve(b, e.getValue(), referenceType, referenceId);
                result.add(new ReservedLine(e.getKey(), e.getValue(), true));
            } else {
                result.add(new ReservedLine(e.getKey(), e.getValue(), false));
            }
        }
        return new ReservationResult(referenceType, referenceId, result, false);
    }

    /** Releases every ACTIVE reservation of the reference. Returns the number of reservations released. */
    @Transactional
    public int release(String referenceType, String referenceId, String reason) {
        validateReference(referenceType, referenceId);
        List<InventoryReservation> active = reservations.lockByReference(referenceType, referenceId).stream()
                .filter(r -> r.getStatus() == ReservationStatus.ACTIVE).toList();
        if (active.isEmpty()) {
            return 0;
        }
        Map<Long, InventoryBalance> locked = ledger.lockExisting(
                active.stream().map(InventoryReservation::getVariantId).toList());
        String why = reason == null || reason.isBlank() ? "Reservation released" : trim(reason, 200);
        active.forEach(r -> ledger.release(locked.get(r.getVariantId()), r, why));
        return active.size();
    }

    /** Issues every ACTIVE reservation of the reference exactly once. */
    @Transactional
    public IssueResult issue(String referenceType, String referenceId) {
        validateReference(referenceType, referenceId);
        List<InventoryReservation> all = reservations.lockByReference(referenceType, referenceId);
        if (all.isEmpty()) {
            throw new BusinessRuleException("RESERVATION_NOT_FOUND", "No stock is reserved for this reference.");
        }
        List<InventoryReservation> active = all.stream().filter(r -> r.getStatus() == ReservationStatus.ACTIVE)
                .toList();
        if (active.isEmpty()) {
            boolean anyIssued = all.stream().anyMatch(r -> r.getStatus() == ReservationStatus.ISSUED);
            if (!anyIssued) {
                throw new BusinessRuleException("RESERVATION_RELEASED",
                        "The reservation was released and cannot be issued.");
            }
            return new IssueResult(referenceType, referenceId, issuedLines(all), true);
        }
        Map<Long, InventoryBalance> locked = ledger.lockExisting(
                active.stream().map(InventoryReservation::getVariantId).toList());
        active.forEach(r -> ledger.issue(locked.get(r.getVariantId()), r));
        return new IssueResult(referenceType, referenceId, issuedLines(active), false);
    }

    /** Current reservations of a reference (any status), for Module 4 order details. */
    @Transactional(readOnly = true)
    public List<ReservedLine> reservationsOf(String referenceType, String referenceId) {
        return reservations.findByReferenceTypeAndReferenceIdOrderByVariantId(referenceType, referenceId).stream()
                .filter(r -> r.getStatus() == ReservationStatus.ACTIVE)
                .map(r -> new ReservedLine(r.getVariantId(), r.getQuantity(), true)).toList();
    }

    /** reservationsOf for many references in one query, keyed by reference id (references with none are left out). */
    @Transactional(readOnly = true)
    public Map<String, List<ReservedLine>> reservationsOf(String referenceType, java.util.Collection<String> referenceIds) {
        Map<String, List<ReservedLine>> result = new java.util.HashMap<>();
        if (referenceIds == null || referenceIds.isEmpty()) {
            return result;
        }
        reservations.findByReferenceTypeAndReferenceIdInOrderByVariantId(referenceType, referenceIds).stream()
                .filter(r -> r.getStatus() == ReservationStatus.ACTIVE)
                .forEach(r -> result.computeIfAbsent(r.getReferenceId(), k -> new java.util.ArrayList<>())
                        .add(new ReservedLine(r.getVariantId(), r.getQuantity(), true)));
        return result;
    }

    private ReservationResult replay(String type, String id, Map<Long, Integer> wanted,
            List<InventoryReservation> existing) {
        Map<Long, Integer> held = new TreeMap<>();
        existing.forEach(r -> held.merge(r.getVariantId(), r.getQuantity(), Integer::sum));
        boolean allActive = existing.stream().allMatch(r -> r.getStatus() == ReservationStatus.ACTIVE);
        Map<Long, Integer> trackedWanted = new TreeMap<>(wanted);
        trackedWanted.keySet().retainAll(held.keySet());
        if (!allActive || !held.equals(trackedWanted)) {
            throw new ConflictException("RESERVATION_EXISTS",
                    "Stock was already reserved, released or issued for this reference with different items.");
        }
        List<ReservedLine> lines = wanted.entrySet().stream()
                .map(e -> new ReservedLine(e.getKey(), e.getValue(), held.containsKey(e.getKey()))).toList();
        return new ReservationResult(type, id, lines, true);
    }

    private static List<IssuedLine> issuedLines(List<InventoryReservation> list) {
        return list.stream().filter(r -> r.getStatus() == ReservationStatus.ISSUED)
                .map(r -> new IssuedLine(r.getVariantId(), r.getQuantity(), r.getIssuedUnitCost())).toList();
    }

    private static void validateReference(String type, String id) {
        if (type == null || !REFERENCE_TYPE.matcher(type).matches() || id == null || id.isBlank()
                || id.length() > 60) {
            throw new BusinessRuleException("INVALID_REFERENCE", "A valid reference type and id are required.");
        }
    }

    private static String trim(String s, int max) {
        String t = s.strip();
        return t.length() > max ? t.substring(0, max) : t;
    }

    /** 422 STOCK_UNAVAILABLE with the lines that could not be covered. */
    public static class StockUnavailableException extends BusinessRuleException {

        private final transient List<Shortage> shortages;

        public StockUnavailableException(List<Shortage> shortages) {
            super("STOCK_UNAVAILABLE", shortages.size() == 1
                    ? "Only " + shortages.get(0).available() + " unit(s) are available for one of the items."
                    : shortages.size() + " items do not have enough stock available.");
            this.shortages = List.copyOf(shortages);
        }

        public List<Shortage> shortages() {
            return shortages;
        }
    }
}
