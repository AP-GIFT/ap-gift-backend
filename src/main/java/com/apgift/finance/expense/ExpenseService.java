package com.apgift.finance.expense;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.audit.AuditLogService.Actor;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.exception.ResourceNotFoundException;
import com.apgift.common.files.FileStorageService;
import com.apgift.common.files.FileVisibility;
import com.apgift.common.files.StoredFile;
import com.apgift.common.files.UploadPolicy;
import com.apgift.common.response.PageResponse;
import com.apgift.common.util.BusinessTime;
import com.apgift.common.util.Money;
import com.apgift.finance.api.OwnerGuard;
import com.apgift.finance.payable.PayoutMethod;
import com.apgift.finance.payment.OutstandingBalance;
import com.apgift.orders.api.OrderContracts.OrderSummary;
import com.apgift.orders.api.OrderQueryService;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

/**
 * Expense management (A12). An expense linked to an order is a direct cost of that order and is counted only in that
 * order's costing; unlinked expenses are general operating expenses. Supplier purchases and outsourced job costs are
 * NOT expenses (they are paid under Payments), so nothing is counted twice.
 */
@Service
public class ExpenseService {

    /** Expense receipt or invoice: JPG, PNG, WebP or PDF up to 5 MB, PRIVATE (owner only). */
    public static final UploadPolicy EXPENSE_RECEIPT = new UploadPolicy("EXPENSE_RECEIPT",
            Set.of(UploadPolicy.JPEG, UploadPolicy.PNG, UploadPolicy.WEBP, UploadPolicy.PDF), 5L * 1024 * 1024,
            FileVisibility.PRIVATE);

    private final ExpenseRepository expenses;
    private final ExpenseCategoryRepository categories;
    private final ExpenseHistoryRepository history;
    private final OrderQueryService orders;
    private final FileStorageService files;
    private final BusinessTime time;
    private final AuditLogService audit;
    private final JsonMapper json;

    public ExpenseService(ExpenseRepository expenses, ExpenseCategoryRepository categories,
            ExpenseHistoryRepository history, OrderQueryService orders, FileStorageService files, BusinessTime time,
            AuditLogService audit, JsonMapper json) {
        this.expenses = expenses;
        this.categories = categories;
        this.history = history;
        this.orders = orders;
        this.files = files;
        this.time = time;
        this.audit = audit;
        this.json = json;
    }

    public record ExpenseCommand(LocalDate expenseDate, Long categoryId, String payee, BigDecimal amount,
            PayoutMethod paymentMethod, String orderReference, String externalReference, String notes,
            boolean confirmDuplicate, Long version, String reason, String idempotencyKey) {
    }

    /** kind: DIRECT_ORDER_COST (linked to an order) or GENERAL. */
    public record ExpenseView(long id, String reference, LocalDate expenseDate, long categoryId, String categoryName,
            String payee, BigDecimal amount, PayoutMethod paymentMethod, String orderReference, String kind,
            String externalReference, String notes, String receiptUrl, String receiptName, String status,
            String voidReason, Instant voidedAt, Instant createdAt, Instant updatedAt, long version) {
    }

    public record HistoryView(long id, String action, String reason, Instant at, Map<String, Object> snapshot) {
    }

    public record ExpenseDetail(ExpenseView expense, List<HistoryView> history) {
    }

    public record ExpensePage(PageResponse<ExpenseView> page, BigDecimal activeTotal) {
    }

    public record CategoryView(long id, String name, String description, boolean active, int displayOrder,
            long expenseCount, long version) {
    }

    public record CategoryCommand(String name, String description, Boolean active, Integer displayOrder,
            Long version) {
    }

    /** Totals of active expenses in a date range, split so order-linked costs are never double counted. */
    public record ExpenseTotals(BigDecimal general, BigDecimal directOrderCosts, BigDecimal total,
            Map<String, BigDecimal> generalByCategory) {
    }

    // ----- categories

    @Transactional(readOnly = true)
    public List<CategoryView> categories() {
        OwnerGuard.requireOwner();
        return categories.findAllByOrderByDisplayOrderAscNameAsc().stream().map(this::view).toList();
    }

    @Transactional
    public CategoryView createCategory(CategoryCommand command) {
        OwnerGuard.requireOwner();
        String name = categoryName(command.name());
        if (categories.findByNameIgnoreCase(name).isPresent()) {
            throw new ConflictException("CATEGORY_NAME_TAKEN", "A category with this name already exists.");
        }
        ExpenseCategory saved = categories.saveAndFlush(new ExpenseCategory(name, description(command.description()),
                command.displayOrder() == null ? 100 : command.displayOrder()));
        audit.record("EXPENSE_CATEGORY_CREATED", "EXPENSE_CATEGORY", saved.getId(), Map.of("name", name));
        return view(saved);
    }

    @Transactional
    public CategoryView updateCategory(long id, CategoryCommand command) {
        OwnerGuard.requireOwner();
        ExpenseCategory c = categories.findById(id).orElseThrow(() -> new ResourceNotFoundException("Category", id));
        if (command.version() != null && command.version() != c.getVersion()) {
            throw stale();
        }
        String name = command.name() == null ? null : categoryName(command.name());
        if (name != null && categories.findByNameIgnoreCase(name).filter(o -> !o.getId().equals(id)).isPresent()) {
            throw new ConflictException("CATEGORY_NAME_TAKEN", "A category with this name already exists.");
        }
        c.update(name, command.description() == null ? null : description(command.description()) == null ? ""
                : description(command.description()), command.active(), command.displayOrder());
        categories.saveAndFlush(c);
        audit.record("EXPENSE_CATEGORY_UPDATED", "EXPENSE_CATEGORY", c.getId(), Map.of("name", c.getName(),
                "active", c.isActive()));
        return view(c);
    }

    // ----- expenses

    @Transactional(readOnly = true)
    public ExpensePage list(LocalDate from, LocalDate to, Long categoryId, String status, String kind, String q,
            String orderReference, int page, int size) {
        OwnerGuard.requireOwner();
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessRuleException("INVALID_DATE_RANGE", "The start date must be on or before the end date.");
        }
        Expense.Status statusFilter = status == null || status.isBlank() ? null
                : parse(Expense.Status.class, status, "EXPENSE_STATUS_INVALID");
        String k = kind == null || kind.isBlank() ? null : kind.trim().toUpperCase(Locale.ROOT);
        Specification<Expense> spec = (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            if (from != null) {
                where.add(cb.greaterThanOrEqualTo(root.get("expenseDate"), from));
            }
            if (to != null) {
                where.add(cb.lessThanOrEqualTo(root.get("expenseDate"), to));
            }
            if (categoryId != null) {
                where.add(cb.equal(root.get("categoryId"), categoryId));
            }
            if (statusFilter != null) {
                where.add(cb.equal(root.get("status"), statusFilter));
            }
            if ("DIRECT_ORDER_COST".equals(k)) {
                where.add(cb.isNotNull(root.get("orderId")));
            } else if ("GENERAL".equals(k)) {
                where.add(cb.isNull(root.get("orderId")));
            }
            if (orderReference != null && !orderReference.isBlank()) {
                where.add(cb.equal(cb.lower(root.get("orderReference")),
                        orderReference.trim().toLowerCase(Locale.ROOT)));
            }
            if (q != null && !q.isBlank()) {
                String like = "%" + q.trim().toLowerCase(Locale.ROOT).replace("%", "") + "%";
                where.add(cb.or(cb.like(cb.lower(root.get("payee")), like),
                        cb.like(cb.lower(root.get("reference")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("notes"), "")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("externalReference"), "")), like)));
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
        BigDecimal total = Money.of(expenses.findAll(spec).stream().filter(Expense::isActive)
                .map(Expense::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
        Page<Expense> result = expenses.findAll(spec, PageRequest.of(Math.max(0, page), Math.min(100,
                Math.max(1, size)), Sort.by(Sort.Direction.DESC, "expenseDate").and(Sort.by(Sort.Direction.DESC,
                        "id"))));
        Map<Long, String> names = categoryNames();
        return new ExpensePage(PageResponse.from(result, e -> view(e, names)), total);
    }

    @Transactional(readOnly = true)
    public ExpenseDetail get(long id) {
        OwnerGuard.requireOwner();
        return detail(require(id));
    }

    @Transactional
    public ExpenseDetail create(ExpenseCommand command) {
        Actor owner = OwnerGuard.requireOwner();
        String key = command.idempotencyKey();
        if (key == null || key.isBlank() || key.length() > 100) {
            throw new BusinessRuleException("IDEMPOTENCY_KEY_REQUIRED", "An idempotency key (max 100) is required.");
        }
        Expense repeated = expenses.findByIdempotencyKey(key).orElse(null);
        if (repeated != null) {
            return detail(repeated);
        }
        Expense e = new Expense("EXP-%d-%05d".formatted(time.today().getYear(), expenses.nextReferenceNumber()), key);
        apply(e, command, -1L);
        Expense saved = expenses.saveAndFlush(e);
        record(saved, "CREATED", null, owner);
        return detail(saved);
    }

    @Transactional
    public ExpenseDetail update(long id, ExpenseCommand command) {
        Actor owner = OwnerGuard.requireOwner();
        Expense e = require(id);
        if (!e.isActive()) {
            throw new ConflictException("EXPENSE_VOIDED", "A voided expense cannot be edited.");
        }
        if (command.version() != null && command.version() != e.getVersion()) {
            throw stale();
        }
        String reason = reason(command.reason(), "CORRECTION_REASON_REQUIRED", "Give the reason for the correction");
        apply(e, command, e.getId());
        expenses.saveAndFlush(e);
        record(e, "UPDATED", reason, owner);
        return detail(e);
    }

    @Transactional
    public ExpenseDetail voidExpense(long id, String reason, Long version) {
        Actor owner = OwnerGuard.requireOwner();
        Expense e = require(id);
        if (!e.isActive()) {
            throw new ConflictException("EXPENSE_VOIDED", "This expense was already voided.");
        }
        if (version != null && version != e.getVersion()) {
            throw stale();
        }
        String why = reason(reason, "VOID_REASON_REQUIRED", "Give the reason for voiding");
        e.voidExpense(why, time.now());
        expenses.saveAndFlush(e);
        record(e, "VOIDED", why, owner);
        return detail(e);
    }

    @Transactional
    public ExpenseDetail attachReceipt(long id, MultipartFile file) {
        Actor owner = OwnerGuard.requireOwner();
        Expense e = require(id);
        if (!e.isActive()) {
            throw new ConflictException("EXPENSE_VOIDED", "A voided expense cannot be changed.");
        }
        StoredFile stored = files.store(file, EXPENSE_RECEIPT, owner.userId());
        e.attachReceipt(stored.getId());
        expenses.saveAndFlush(e);
        record(e, "RECEIPT_ATTACHED", null, owner);
        return detail(e);
    }

    // ----- figures for costing and summaries

    /** Active expenses linked to one order: the direct costs the owner recorded for it. */
    @Transactional(readOnly = true)
    public List<ExpenseView> directCostsForOrder(long orderId) {
        Map<Long, String> names = categoryNames();
        return expenses.findByOrderIdAndStatusOrderByExpenseDateAscIdAsc(orderId, Expense.Status.ACTIVE).stream()
                .map(e -> view(e, names)).toList();
    }

    /** directCostsForOrder for many orders in one query, keyed by order id (orders with none are left out). */
    @Transactional(readOnly = true)
    public Map<Long, List<ExpenseView>> directCostsForOrders(java.util.Collection<Long> orderIds) {
        if (orderIds == null || orderIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> names = categoryNames();
        return expenses.findByOrderIdInAndStatusOrderByExpenseDateAscIdAsc(orderIds, Expense.Status.ACTIVE).stream()
                .collect(Collectors.groupingBy(Expense::getOrderId, Collectors.mapping(e -> view(e, names),
                        Collectors.toList())));
    }

    @Transactional(readOnly = true)
    public ExpenseTotals totalsBetween(LocalDate from, LocalDate to) {
        Map<Long, String> names = categoryNames();
        List<Expense> list = expenses.findByExpenseDateBetweenAndStatus(from, to, Expense.Status.ACTIVE);
        BigDecimal general = Money.of(list.stream().filter(e -> e.getOrderId() == null).map(Expense::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal direct = Money.of(list.stream().filter(e -> e.getOrderId() != null).map(Expense::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        Map<String, BigDecimal> byCategory = list.stream().filter(e -> e.getOrderId() == null)
                .collect(Collectors.groupingBy(e -> names.getOrDefault(e.getCategoryId(), "Unknown"),
                        LinkedHashMap::new, Collectors.reducing(Money.of(BigDecimal.ZERO), Expense::getAmount,
                                BigDecimal::add)));
        return new ExpenseTotals(general, direct, Money.of(general.add(direct)), byCategory);
    }

    // ----- internals

    private void apply(Expense e, ExpenseCommand c, long excludeId) {
        if (c.expenseDate() == null || c.expenseDate().isAfter(time.today())) {
            throw new BusinessRuleException("EXPENSE_DATE_INVALID", "Enter the expense date (not in the future).");
        }
        if (c.categoryId() == null) {
            throw new BusinessRuleException("CATEGORY_REQUIRED", "Choose a category.");
        }
        ExpenseCategory category = categories.findById(c.categoryId())
                .orElseThrow(() -> new BusinessRuleException("CATEGORY_NOT_FOUND", "Choose an existing category."));
        if (!category.isActive() && !category.getId().equals(e.getCategoryId())) {
            throw new BusinessRuleException("CATEGORY_INACTIVE", "This category is hidden. Choose another one.");
        }
        String payee = c.payee() == null ? "" : c.payee().trim();
        if (payee.isEmpty() || payee.length() > 150) {
            throw new BusinessRuleException("PAYEE_REQUIRED", "Enter who was paid (up to 150 characters).");
        }
        BigDecimal amount = OutstandingBalance.requireAmount(c.amount(), "The amount");
        if (c.paymentMethod() == null) {
            throw new BusinessRuleException("PAYMENT_METHOD_REQUIRED", "Choose how the expense was paid.");
        }
        Long orderId = null;
        String orderRef = null;
        if (c.orderReference() != null && !c.orderReference().isBlank()) {
            OrderSummary order = orders.findByReference(c.orderReference().trim())
                    .orElseThrow(() -> new BusinessRuleException("ORDER_NOT_FOUND",
                            "No order has the reference " + c.orderReference().trim() + "."));
            orderId = order.orderId();
            orderRef = order.reference();
        }
        String external = trim(c.externalReference(), 100, "EXTERNAL_REFERENCE_TOO_LONG", "Reference");
        String notes = trim(c.notes(), 1000, "NOTES_TOO_LONG", "Notes");
        if (!c.confirmDuplicate()) {
            List<Expense> dupes = expenses.possibleDuplicates(c.expenseDate(), amount, payee, excludeId);
            if (!dupes.isEmpty()) {
                throw new ConflictException("DUPLICATE_EXPENSE_SUSPECTED", "Expense " + dupes.get(0).getReference()
                        + " has the same date, payee and amount. Save again with confirmDuplicate to keep both.");
            }
        }
        e.apply(c.expenseDate(), category.getId(), payee, amount, c.paymentMethod(), orderId, orderRef, external,
                notes);
    }

    private void record(Expense e, String action, String reason, Actor actor) {
        Map<String, Object> snapshot = snapshot(e);
        history.save(new ExpenseHistory(e.getId(), action, json.writeValueAsString(snapshot), reason, actor.userId(),
                time.now()));
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("reference", e.getReference());
        details.put("amount", e.getAmount().toPlainString());
        details.put("reason", reason);
        audit.record("EXPENSE_" + action, "EXPENSE", e.getId(), details);
    }

    private static Map<String, Object> snapshot(Expense e) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("expenseDate", e.getExpenseDate().toString());
        s.put("categoryId", e.getCategoryId());
        s.put("payee", e.getPayee());
        s.put("amount", e.getAmount().toPlainString());
        s.put("paymentMethod", e.getPaymentMethod().name());
        s.put("orderReference", e.getOrderReference());
        s.put("externalReference", e.getExternalReference());
        s.put("notes", e.getNotes());
        s.put("receiptFileId", e.getReceiptFileId());
        s.put("status", e.getStatus().name());
        s.put("voidReason", e.getVoidReason());
        return s;
    }

    @SuppressWarnings("unchecked")
    private ExpenseDetail detail(Expense e) {
        List<HistoryView> h = history.findByExpenseIdOrderByCreatedAtAscIdAsc(e.getId()).stream()
                .map(x -> new HistoryView(x.getId(), x.getAction(), x.getReason(), x.getCreatedAt(),
                        (Map<String, Object>) json.readValue(x.getSnapshot(), Map.class)))
                .toList();
        return new ExpenseDetail(view(e, categoryNames()), h);
    }

    private ExpenseView view(Expense e, Map<Long, String> names) {
        StoredFile receipt = e.getReceiptFileId() == null ? null : files.findActive(e.getReceiptFileId()).orElse(null);
        return new ExpenseView(e.getId(), e.getReference(), e.getExpenseDate(), e.getCategoryId(),
                names.get(e.getCategoryId()), e.getPayee(), e.getAmount(), e.getPaymentMethod(),
                e.getOrderReference(), e.getOrderId() == null ? "GENERAL" : "DIRECT_ORDER_COST",
                e.getExternalReference(), e.getNotes(),
                receipt == null ? null : FileStorageService.urlOf(receipt.getPublicId()),
                receipt == null ? null : receipt.getOriginalName(), e.getStatus().name(), e.getVoidReason(),
                e.getVoidedAt(), e.getCreatedAt(), e.getUpdatedAt(), e.getVersion());
    }

    private CategoryView view(ExpenseCategory c) {
        return new CategoryView(c.getId(), c.getName(), c.getDescription(), c.isActive(), c.getDisplayOrder(),
                expenses.countByCategoryId(c.getId()), c.getVersion());
    }

    private Map<Long, String> categoryNames() {
        return categories.findAll().stream()
                .collect(Collectors.toMap(ExpenseCategory::getId, ExpenseCategory::getName, (a, b) -> a));
    }

    private Expense require(long id) {
        return expenses.findById(id).orElseThrow(() -> new ResourceNotFoundException("Expense", id));
    }

    private static String categoryName(String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty() || n.length() > 60) {
            throw new BusinessRuleException("CATEGORY_NAME_REQUIRED", "Enter a category name (up to 60 characters).");
        }
        return n;
    }

    private static String description(String value) {
        String d = value == null ? null : value.trim();
        if (d != null && d.length() > 200) {
            throw new BusinessRuleException("DESCRIPTION_TOO_LONG", "Keep the description under 200 characters.");
        }
        return d == null || d.isEmpty() ? null : d;
    }

    private static String reason(String value, String code, String what) {
        String r = value == null ? "" : value.trim();
        if (r.isEmpty() || r.length() > 300) {
            throw new BusinessRuleException(code, what + " (up to 300 characters).");
        }
        return r;
    }

    private static String trim(String value, int max, String code, String what) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String v = value.trim();
        if (v.length() > max) {
            throw new BusinessRuleException(code, what + " can be at most " + max + " characters.");
        }
        return v;
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String value, String code) {
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessRuleException(code, "Unknown value: " + value);
        }
    }

    private static ConflictException stale() {
        return new ConflictException("STALE_DATA", "This record was changed by someone else. Reload and try again.");
    }
}
