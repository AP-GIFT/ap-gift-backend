package com.apgift.inventory.supplier;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.exception.ResourceNotFoundException;
import com.apgift.common.response.PageResponse;
import com.apgift.inventory.integration.SupplierPaymentInfoProvider;
import com.apgift.inventory.purchase.PurchaseRepository;
import com.apgift.inventory.supplier.SupplierDtos.SupplierDetail;
import com.apgift.inventory.supplier.SupplierDtos.SupplierRequest;
import com.apgift.inventory.supplier.SupplierDtos.SupplierRow;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Supplier directory (A08 Suppliers). Suppliers are deactivated, never deleted. */
@Service
public class SupplierService {

    private final SupplierRepository suppliers;
    private final PurchaseRepository purchases;
    private final AuditLogService audit;
    private final ObjectProvider<SupplierPaymentInfoProvider> payments;

    public SupplierService(SupplierRepository suppliers, PurchaseRepository purchases, AuditLogService audit,
            ObjectProvider<SupplierPaymentInfoProvider> payments) {
        this.suppliers = suppliers;
        this.purchases = purchases;
        this.audit = audit;
        this.payments = payments;
    }

    public record Filter(String q, String type, Boolean active) {
    }

    private record Totals(long count, BigDecimal total, LocalDate last) {
    }

    @Transactional(readOnly = true)
    public PageResponse<SupplierRow> list(Filter f, int page, int size) {
        Page<Supplier> result = suppliers.findAll(spec(f),
                PageRequest.of(Math.max(0, page), Math.clamp(size, 1, 100), Sort.by("name").ascending()));
        List<Long> ids = result.getContent().stream().map(Supplier::getId).toList();
        Map<Long, Totals> totals = totals(ids);
        Map<Long, BigDecimal> outstanding = outstanding(ids);
        return PageResponse.from(result, s -> {
            Totals t = totals.getOrDefault(s.getId(), new Totals(0, BigDecimal.ZERO.setScale(2), null));
            return new SupplierRow(s.getId(), s.getName(), s.getContactPerson(), s.getPhone(), s.getEmail(),
                    s.getSupplierType(), s.isActive(), t.count(), t.total(), t.last(), outstanding.get(s.getId()));
        });
    }

    @Transactional(readOnly = true)
    public SupplierDetail get(long id) {
        return detail(require(id));
    }

    @Transactional(readOnly = true)
    public List<String> types() {
        return suppliers.findTypes();
    }

    @Transactional
    public SupplierDetail create(SupplierRequest r) {
        String name = r.name().strip();
        if (suppliers.existsByNameIgnoreCase(name)) {
            throw duplicate();
        }
        Supplier s = new Supplier(name);
        apply(s, r, name);
        suppliers.saveAndFlush(s);
        audit.record("SUPPLIER_CREATED", "SUPPLIER", s.getId(), Map.of("name", name));
        return detail(s);
    }

    @Transactional
    public SupplierDetail update(long id, SupplierRequest r) {
        Supplier s = require(id);
        if (r.version() == null || r.version() != s.getVersion()) {
            throw new ConflictException("STALE_DATA", "This record was changed by someone else. Reload and try again.");
        }
        String name = r.name().strip();
        if (suppliers.existsByNameIgnoreCaseAndIdNot(name, id)) {
            throw duplicate();
        }
        apply(s, r, name);
        suppliers.saveAndFlush(s);
        audit.record("SUPPLIER_UPDATED", "SUPPLIER", s.getId(), Map.of("name", name, "active", s.isActive()));
        return detail(s);
    }

    private static void apply(Supplier s, SupplierRequest r, String name) {
        s.update(name, strip(r.contactPerson()), strip(r.phone()), strip(r.email()), strip(r.address()),
                strip(r.supplierType()), strip(r.notes()), r.active() == null || r.active());
    }

    private SupplierDetail detail(Supplier s) {
        Totals t = totals(List.of(s.getId())).getOrDefault(s.getId(), new Totals(0, BigDecimal.ZERO.setScale(2), null));
        return new SupplierDetail(s.getId(), s.getName(), s.getContactPerson(), s.getPhone(), s.getEmail(),
                s.getAddress(), s.getSupplierType(), s.getNotes(), s.isActive(), t.count(), t.total(), t.last(),
                outstanding(List.of(s.getId())).get(s.getId()), payments.getIfAvailable() != null, s.getCreatedAt(),
                s.getUpdatedAt(), s.getVersion());
    }

    private Map<Long, Totals> totals(List<Long> ids) {
        Map<Long, Totals> map = new HashMap<>();
        if (!ids.isEmpty()) {
            for (Object[] row : purchases.supplierTotals(ids)) {
                map.put((Long) row[0], new Totals((Long) row[1], ((BigDecimal) row[2]).setScale(2),
                        (LocalDate) row[3]));
            }
        }
        return map;
    }

    private Map<Long, BigDecimal> outstanding(List<Long> ids) {
        SupplierPaymentInfoProvider provider = payments.getIfAvailable();
        if (provider == null || ids.isEmpty()) {
            return Map.of();
        }
        try {
            Map<Long, BigDecimal> result = provider.outstandingBySupplier(ids);
            return result == null ? Map.of() : result;
        } catch (RuntimeException ex) {
            return Map.of();
        }
    }

    private Supplier require(long id) {
        return suppliers.findById(id).orElseThrow(() -> new ResourceNotFoundException("Supplier", id));
    }

    private static Specification<Supplier> spec(Filter f) {
        return (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            if (f.q() != null && !f.q().isBlank()) {
                String like = "%" + f.q().strip().toLowerCase(Locale.ROOT).replace("%", "\\%").replace("_", "\\_") + "%";
                where.add(cb.or(cb.like(cb.lower(root.get("name")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("contactPerson"), "")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("phone"), "")), like)));
            }
            if (f.type() != null && !f.type().isBlank()) {
                where.add(cb.equal(cb.lower(root.get("supplierType")), f.type().strip().toLowerCase(Locale.ROOT)));
            }
            if (f.active() != null) {
                where.add(cb.equal(root.get("active"), f.active()));
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
    }

    private static ConflictException duplicate() {
        return new ConflictException("SUPPLIER_NAME_EXISTS", "A supplier with this name already exists.");
    }

    private static String strip(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
