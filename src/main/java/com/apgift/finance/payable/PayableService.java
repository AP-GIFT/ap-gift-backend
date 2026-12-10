package com.apgift.finance.payable;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.audit.AuditLogService.Actor;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.exception.ResourceNotFoundException;
import com.apgift.common.util.BusinessTime;
import com.apgift.common.util.Money;
import com.apgift.finance.api.OwnerGuard;
import com.apgift.finance.payment.OutstandingBalance;
import com.apgift.inventory.api.InventoryCostService;
import com.apgift.inventory.api.InventoryCostService.PurchaseCost;
import com.apgift.inventory.purchase.ReceivingStatus;
import com.apgift.quotations.api.OutsourcedCostService;
import com.apgift.quotations.api.QuotationContracts.JobCost;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Supplier payments (against Module 6 purchases) and service provider payments (against Module 5 outsourced jobs).
 * Amounts owed come from the owning modules: the purchase total cost (Module 6) and the job's recorded actual cost
 * (Module 5). Module 7 only records the money paid and calculates balances. Partial payments are allowed;
 * overpayment and payments on cancelled purchases are refused.
 */
@Service
public class PayableService {

    /** Purchases and jobs from any date; the shop's volume is small. */
    static final LocalDate ALL_FROM = LocalDate.of(2000, 1, 1);
    static final LocalDate ALL_TO = LocalDate.of(2999, 12, 31);

    private final PayablePaymentRepository payments;
    private final InventoryCostService inventory;
    private final OutsourcedCostService jobs;
    private final BusinessTime time;
    private final AuditLogService audit;

    public PayableService(PayablePaymentRepository payments, InventoryCostService inventory,
            OutsourcedCostService jobs, BusinessTime time, AuditLogService audit) {
        this.payments = payments;
        this.inventory = inventory;
        this.jobs = jobs;
        this.time = time;
        this.audit = audit;
    }

    /**
     * Payment state of one purchase or job. status: NOT_PAID, PARTIALLY_PAID, PAID, NOT_APPLICABLE (cancelled
     * purchase without payments) or CREDIT_DUE (cancelled purchase that was already paid: the supplier owes the
     * shop).
     */
    public record Payable(PayeeType payeeType, long sourceId, String sourceReference, long payeeId, String payeeName,
            LocalDate sourceDate, String sourceStatus, BigDecimal amountDue, BigDecimal paid, BigDecimal outstanding,
            String status, String linkedOrderReference) {
    }

    public record PayableView(long id, PayeeType payeeType, String sourceReference, String payeeName,
            BigDecimal amount, LocalDate paidOn, PayoutMethod method, String reference, String notes, String status,
            String voidReason, Instant voidedAt, Instant recordedAt) {
    }

    public record PayableDetail(Payable payable, List<PayableView> payments) {
    }

    public record PayCommand(BigDecimal amount, LocalDate paidOn, PayoutMethod method, String reference,
            String notes, String idempotencyKey) {
    }

    // ----- supplier payables (Module 6 purchases)

    @Transactional(readOnly = true)
    public List<Payable> supplierPayables(String status, Long supplierId, String q) {
        OwnerGuard.requireOwner();
        return filter(supplierPayablesInternal(inventory.purchaseCosts(ALL_FROM, ALL_TO)), status, q).stream()
                .filter(p -> supplierId == null || p.payeeId() == supplierId).toList();
    }

    @Transactional(readOnly = true)
    public PayableDetail supplierPayable(long purchaseId) {
        OwnerGuard.requireOwner();
        PurchaseCost purchase = requirePurchase(purchaseId);
        List<PayablePayment> list = payments.findByPurchaseIdOrderByCreatedAtAscIdAsc(purchaseId);
        return new PayableDetail(purchasePayable(purchase, list), list.stream().map(PayableService::view).toList());
    }

    @Transactional
    public PayableView paySupplier(long purchaseId, PayCommand command) {
        Actor owner = OwnerGuard.requireOwner();
        String key = requireKey(command.idempotencyKey());
        BigDecimal amount = OutstandingBalance.requireAmount(command.amount(), "The payment amount");
        payments.lock(0x5000_0000_0000_0000L + purchaseId);
        PayablePayment repeated = repeat(key, PayeeType.SUPPLIER, purchaseId, amount);
        if (repeated != null) {
            return view(repeated);
        }
        PurchaseCost purchase = requirePurchase(purchaseId);
        if (purchase.receivingStatus() == ReceivingStatus.CANCELLED) {
            throw new ConflictException("PURCHASE_CANCELLED", "This purchase was cancelled; nothing is payable.");
        }
        Payable state = purchasePayable(purchase, payments.findByPurchaseIdOrderByCreatedAtAscIdAsc(purchaseId));
        validate(command, amount, state);
        PayablePayment saved = payments.saveAndFlush(new PayablePayment(PayeeType.SUPPLIER, purchaseId, null,
                purchase.supplierId(), purchase.supplierName(), purchase.reference(), amount, command.paidOn(),
                command.method(), trim(command.reference()), trim(command.notes()), key, owner.userId()));
        auditPayment("SUPPLIER_PAYMENT_RECORDED", saved);
        return view(saved);
    }

    // ----- service provider payables (Module 5 jobs with a recorded actual cost)

    @Transactional(readOnly = true)
    public List<Payable> providerPayables(String status, Long providerId, String q) {
        OwnerGuard.requireOwner();
        return filter(providerPayablesInternal(), status, q).stream()
                .filter(p -> providerId == null || p.payeeId() == providerId).toList();
    }

    @Transactional(readOnly = true)
    public PayableDetail providerPayable(long jobId) {
        OwnerGuard.requireOwner();
        JobCost job = requirePayableJob(jobId);
        List<PayablePayment> list = payments.findByJobIdOrderByCreatedAtAscIdAsc(jobId);
        return new PayableDetail(jobPayable(job, list), list.stream().map(PayableService::view).toList());
    }

    @Transactional
    public PayableView payProvider(long jobId, PayCommand command) {
        Actor owner = OwnerGuard.requireOwner();
        String key = requireKey(command.idempotencyKey());
        BigDecimal amount = OutstandingBalance.requireAmount(command.amount(), "The payment amount");
        payments.lock(0x6000_0000_0000_0000L + jobId);
        PayablePayment repeated = repeat(key, PayeeType.SERVICE_PROVIDER, jobId, amount);
        if (repeated != null) {
            return view(repeated);
        }
        JobCost job = requirePayableJob(jobId);
        Payable state = jobPayable(job, payments.findByJobIdOrderByCreatedAtAscIdAsc(jobId));
        validate(command, amount, state);
        PayablePayment saved = payments.saveAndFlush(new PayablePayment(PayeeType.SERVICE_PROVIDER, null, jobId,
                job.providerId(), job.providerName(), job.jobReference(), amount, command.paidOn(), command.method(),
                trim(command.reference()), trim(command.notes()), key, owner.userId()));
        auditPayment("PROVIDER_PAYMENT_RECORDED", saved);
        return view(saved);
    }

    /** Voids a mistaken supplier or provider payment. The row stays in the history with the reason. */
    @Transactional
    public PayableView voidPayment(long paymentId, String reason) {
        Actor owner = OwnerGuard.requireOwner();
        String why = trim(reason);
        if (why == null || why.length() > 300) {
            throw new BusinessRuleException("VOID_REASON_REQUIRED", "Give the reason (up to 300 characters).");
        }
        PayablePayment p = payments.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));
        payments.lock((p.getPayeeType() == PayeeType.SUPPLIER ? 0x5000_0000_0000_0000L : 0x6000_0000_0000_0000L)
                + (p.getPurchaseId() != null ? p.getPurchaseId() : p.getJobId()));
        if (!p.isActive()) {
            throw new ConflictException("PAYMENT_ALREADY_VOIDED", "This payment was already voided.");
        }
        p.voidPayment(why, owner.userId(), time.now());
        payments.saveAndFlush(p);
        audit.record("PAYABLE_PAYMENT_VOIDED", "PAYABLE_PAYMENT", p.getId(),
                Map.of("reference", p.getSourceReference(), "amount", p.getAmount().toPlainString(), "reason", why));
        return view(p);
    }

    // ----- figures for Module 6 (SupplierPaymentInfoProvider), summaries and reports

    @Transactional(readOnly = true)
    public Map<Long, Payable> forPurchases(Collection<Long> purchaseIds) {
        Map<Long, Payable> result = new LinkedHashMap<>();
        if (purchaseIds == null || purchaseIds.isEmpty()) {
            return result;
        }
        Map<Long, List<PayablePayment>> byPurchase = payments.findByPurchaseIdIn(purchaseIds).stream()
                .sorted(java.util.Comparator.comparing(PayablePayment::getCreatedAt).thenComparing(PayablePayment::getId))
                .collect(Collectors.groupingBy(PayablePayment::getPurchaseId));
        for (Long id : purchaseIds) {
            inventory.purchaseCost(id).ifPresent(pc -> result.put(id,
                    purchasePayable(pc, byPurchase.getOrDefault(id, List.of()))));
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<Payable> allSupplierPayables() {
        return supplierPayablesInternal(inventory.purchaseCosts(ALL_FROM, ALL_TO));
    }

    @Transactional(readOnly = true)
    public List<Payable> allProviderPayables() {
        return providerPayablesInternal();
    }

    @Transactional(readOnly = true)
    public List<PayablePayment> paymentsBetween(LocalDate from, LocalDate to) {
        return payments.findByPaidOnBetween(from, to).stream().filter(PayablePayment::isActive).toList();
    }

    /** Active provider payments per job, for order costing (shown next to the job cost, never added twice). */
    @Transactional(readOnly = true)
    public Map<Long, BigDecimal> paidPerJob(Collection<Long> jobIds) {
        if (jobIds.isEmpty()) {
            return Map.of();
        }
        return payments.findByJobIdIn(jobIds).stream().filter(PayablePayment::isActive).collect(Collectors
                .groupingBy(PayablePayment::getJobId, Collectors.reducing(BigDecimal.ZERO.setScale(2),
                        PayablePayment::getAmount, BigDecimal::add)));
    }

    // ----- internals

    private List<Payable> supplierPayablesInternal(List<PurchaseCost> purchases) {
        Map<Long, List<PayablePayment>> byPurchase = purchases.isEmpty() ? Map.of()
                : payments.findByPurchaseIdIn(purchases.stream().map(PurchaseCost::purchaseId).toList()).stream()
                        .collect(Collectors.groupingBy(PayablePayment::getPurchaseId));
        return purchases.stream().map(p -> purchasePayable(p, byPurchase.getOrDefault(p.purchaseId(), List.of())))
                .sorted(Comparator.comparing(Payable::sourceDate).reversed()).toList();
    }

    private List<Payable> providerPayablesInternal() {
        List<JobCost> list = jobs.actualCostsRecordedBetween(Instant.EPOCH, Instant.parse("2999-12-31T00:00:00Z"))
                .stream().filter(j -> j.providerId() != null).toList();
        Map<Long, List<PayablePayment>> byJob = list.isEmpty() ? Map.of()
                : payments.findByJobIdIn(list.stream().map(JobCost::jobId).toList()).stream()
                        .collect(Collectors.groupingBy(PayablePayment::getJobId));
        return list.stream().map(j -> jobPayable(j, byJob.getOrDefault(j.jobId(), List.of())))
                .sorted(Comparator.comparing(Payable::sourceDate, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    static Payable purchasePayable(PurchaseCost p, List<PayablePayment> list) {
        BigDecimal paid = activeTotal(list);
        boolean cancelled = p.receivingStatus() == ReceivingStatus.CANCELLED;
        BigDecimal due = cancelled || p.totalCost() == null ? Money.of(BigDecimal.ZERO) : Money.of(p.totalCost());
        BigDecimal outstanding = OutstandingBalance.outstanding(due, paid);
        String status;
        if (cancelled) {
            status = paid.signum() > 0 ? "CREDIT_DUE" : "NOT_APPLICABLE";
        } else if (due.signum() == 0) {
            status = "NOT_APPLICABLE";
        } else {
            status = state(due, paid);
        }
        return new Payable(PayeeType.SUPPLIER, p.purchaseId(), p.reference(), p.supplierId(), p.supplierName(),
                p.purchaseDate(), p.receivingStatus().name(), due, paid, outstanding, status, null);
    }

    static Payable jobPayable(JobCost j, List<PayablePayment> list) {
        BigDecimal paid = activeTotal(list);
        BigDecimal due = Money.of(j.actualCost());
        LocalDate date = j.actualCostRecordedAt() == null ? null
                : j.actualCostRecordedAt().atZone(java.time.ZoneId.of("Asia/Colombo")).toLocalDate();
        return new Payable(PayeeType.SERVICE_PROVIDER, j.jobId(), j.jobReference(), j.providerId(), j.providerName(),
                date, j.status(), due, paid, OutstandingBalance.outstanding(due, paid), state(due, paid),
                j.orderReference());
    }

    private static String state(BigDecimal due, BigDecimal paid) {
        if (paid.signum() == 0) {
            return "NOT_PAID";
        }
        return paid.compareTo(due) >= 0 ? "PAID" : "PARTIALLY_PAID";
    }

    static BigDecimal activeTotal(List<PayablePayment> list) {
        return Money.of(list.stream().filter(PayablePayment::isActive).map(PayablePayment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private void validate(PayCommand command, BigDecimal amount, Payable state) {
        if (command.method() == null) {
            throw new BusinessRuleException("PAYMENT_METHOD_REQUIRED", "Choose how the payment was made.");
        }
        if (command.paidOn() == null || command.paidOn().isAfter(time.today())) {
            throw new BusinessRuleException("PAYMENT_DATE_INVALID", "Enter the payment date (not in the future).");
        }
        if (amount.compareTo(state.outstanding()) > 0) {
            throw new ConflictException("PAYMENT_EXCEEDS_OUTSTANDING",
                    "The amount is more than the outstanding balance of LKR "
                            + state.outstanding().toPlainString() + ".");
        }
    }

    private PayablePayment repeat(String key, PayeeType type, long sourceId, BigDecimal amount) {
        PayablePayment repeated = payments.findByIdempotencyKey(key).orElse(null);
        if (repeated == null) {
            return null;
        }
        Long source = type == PayeeType.SUPPLIER ? repeated.getPurchaseId() : repeated.getJobId();
        if (repeated.getPayeeType() != type || source == null || source != sourceId
                || repeated.getAmount().compareTo(amount) != 0) {
            throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                    "This idempotency key was already used for a different payment.");
        }
        return repeated;
    }

    private PurchaseCost requirePurchase(long purchaseId) {
        return inventory.purchaseCost(purchaseId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase", purchaseId));
    }

    private JobCost requirePayableJob(long jobId) {
        JobCost job = jobs.actualCostsRecordedBetween(Instant.EPOCH, Instant.parse("2999-12-31T00:00:00Z")).stream()
                .filter(j -> j.jobId() == jobId).findFirst().orElse(null);
        if (job == null) {
            throw new BusinessRuleException("JOB_COST_NOT_RECORDED",
                    "Record the job's actual cost (Outsourced jobs) before paying the provider.");
        }
        if (job.providerId() == null) {
            throw new BusinessRuleException("JOB_HAS_NO_PROVIDER", "This job has no service provider to pay.");
        }
        return job;
    }

    private static List<Payable> filter(List<Payable> list, String status, String q) {
        String s = status == null || status.isBlank() ? null : status.trim().toUpperCase(Locale.ROOT);
        String text = q == null || q.isBlank() ? null : q.trim().toLowerCase(Locale.ROOT);
        return list.stream().filter(p -> s == null || ("OPEN".equals(s)
                ? p.outstanding().signum() > 0 : s.equals(p.status())))
                .filter(p -> text == null || p.sourceReference().toLowerCase(Locale.ROOT).contains(text)
                        || (p.payeeName() != null && p.payeeName().toLowerCase(Locale.ROOT).contains(text))
                        || (p.linkedOrderReference() != null
                                && p.linkedOrderReference().toLowerCase(Locale.ROOT).contains(text)))
                .toList();
    }

    private void auditPayment(String action, PayablePayment p) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("reference", p.getSourceReference());
        details.put("payee", p.getPayeeName());
        details.put("amount", p.getAmount().toPlainString());
        details.put("method", p.getPaymentMethod().name());
        audit.record(action, "PAYABLE_PAYMENT", p.getId(), details);
    }

    static PayableView view(PayablePayment p) {
        return new PayableView(p.getId(), p.getPayeeType(), p.getSourceReference(), p.getPayeeName(), p.getAmount(),
                p.getPaidOn(), p.getPaymentMethod(), p.getReference(), p.getNotes(), p.getStatus().name(),
                p.getVoidReason(), p.getVoidedAt(), p.getCreatedAt());
    }

    private static String requireKey(String key) {
        if (key == null || key.isBlank() || key.length() > 100) {
            throw new BusinessRuleException("IDEMPOTENCY_KEY_REQUIRED", "An idempotency key (max 100) is required.");
        }
        return key;
    }

    private static String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
