package com.apgift.finance.owner;

import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.files.FileStorageService;
import com.apgift.common.files.StoredFile;
import com.apgift.common.response.PageResponse;
import com.apgift.finance.api.OwnerGuard;
import com.apgift.finance.api.PaymentContracts.PaymentSummary;
import com.apgift.finance.api.PaymentContracts.ProofView;
import com.apgift.finance.api.PaymentContracts.TransactionView;
import com.apgift.finance.api.PaymentMethod;
import com.apgift.finance.api.PaymentObligationService;
import com.apgift.finance.api.PaymentProofService;
import com.apgift.finance.api.PaymentRecordingService;
import com.apgift.finance.api.PaymentStatus;
import com.apgift.finance.payment.OutstandingBalance;
import com.apgift.finance.payment.PaymentObligation;
import com.apgift.finance.payment.PaymentObligationRepository;
import com.apgift.finance.payment.PaymentProof;
import com.apgift.finance.payment.PaymentProofRepository;
import com.apgift.finance.payment.PaymentTransaction;
import com.apgift.finance.payment.PaymentTransactionRepository;
import com.apgift.finance.payment.ProofStatus;
import com.apgift.finance.payment.TransactionKind;
import com.apgift.orders.api.OrderContracts.OrderSummary;
import com.apgift.orders.api.OrderQueryService;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owner customer payment screens (A10 customer payments, receipt verification queue, embedded A04 payment panel).
 * Order details (customer name, order status) come from Module 4's {@link OrderQueryService}; balances are calculated
 * only by Module 7.
 */
@Service
public class CustomerPaymentAdminService {

    private final PaymentObligationRepository obligations;
    private final PaymentTransactionRepository transactions;
    private final PaymentProofRepository proofs;
    private final PaymentObligationService obligationService;
    private final PaymentProofService proofService;
    private final PaymentRecordingService recording;
    private final FileStorageService files;
    private final OrderQueryService orders;

    public CustomerPaymentAdminService(PaymentObligationRepository obligations,
            PaymentTransactionRepository transactions, PaymentProofRepository proofs,
            PaymentObligationService obligationService, PaymentProofService proofService,
            PaymentRecordingService recording, FileStorageService files, OrderQueryService orders) {
        this.obligations = obligations;
        this.transactions = transactions;
        this.proofs = proofs;
        this.obligationService = obligationService;
        this.proofService = proofService;
        this.recording = recording;
        this.files = files;
        this.orders = orders;
    }

    /** One customer payment obligation in the A10 table. */
    public record CustomerPaymentRow(String orderReference, String orderType, String orderStatus, String customerName,
            PaymentMethod paymentMethod, PaymentStatus status, BigDecimal amountDue, BigDecimal paid,
            BigDecimal refunded, BigDecimal outstanding, long proofsAwaitingReview, LocalDate lastReceivedOn,
            Instant createdAt) {
    }

    /** A receipt waiting for the owner (verification queue), oldest first. */
    public record ProofQueueItem(UUID proofId, String orderReference, String customerName, BigDecimal amountReported,
            String transactionReference, LocalDate paymentDate, Instant submittedAt, String fileUrl, String fileName,
            BigDecimal amountDue, BigDecimal outstanding) {
    }

    /** Embedded payment panel of one order (A04/A05 and A10 detail). */
    public record OrderPaymentDetail(String orderReference, String orderStatus, String customerName,
            PaymentSummary summary, BigDecimal totalPayments, BigDecimal totalRefunds, List<ProofView> proofs,
            List<TransactionView> ledger, boolean canRecordPayment, boolean canRecordRemittance,
            boolean canRefund) {
    }

    @Transactional(readOnly = true)
    public PageResponse<CustomerPaymentRow> list(String status, String method, String q, int page, int size) {
        OwnerGuard.requireOwner();
        PaymentStatus statusFilter = parse(PaymentStatus.class, status, "PAYMENT_STATUS_INVALID");
        PaymentMethod methodFilter = parse(PaymentMethod.class, method, "PAYMENT_METHOD_INVALID");
        Specification<PaymentObligation> spec = (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            if (statusFilter != null) {
                where.add(cb.equal(root.get("status"), statusFilter));
            }
            if (methodFilter != null) {
                where.add(cb.equal(root.get("paymentMethod"), methodFilter));
            }
            if (q != null && !q.isBlank()) {
                where.add(cb.like(cb.lower(root.get("orderReference")),
                        "%" + q.trim().toLowerCase(Locale.ROOT).replace("%", "") + "%"));
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
        Page<PaymentObligation> result = obligations.findAll(spec, PageRequest.of(Math.max(0, page),
                Math.min(100, Math.max(1, size)), Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("id"))));
        List<Long> ids = result.getContent().stream().map(PaymentObligation::getId).toList();
        Map<Long, List<PaymentTransaction>> ledger = ids.isEmpty() ? Map.of()
                : transactions.findByObligationIdIn(ids).stream()
                        .collect(Collectors.groupingBy(PaymentTransaction::getObligationId));
        Map<Long, Long> awaiting = ids.isEmpty() ? Map.of()
                : proofs.findByObligationIdInAndStatus(ids, ProofStatus.SUBMITTED).stream()
                        .collect(Collectors.groupingBy(PaymentProof::getObligationId, Collectors.counting()));
        Map<Long, OrderSummary> orderById = orders.findAllById(result.getContent().stream()
                .map(PaymentObligation::getOrderId).distinct().toList()).stream()
                .collect(Collectors.toMap(OrderSummary::orderId, Function.identity()));
        return PageResponse.from(result, o -> row(o, ledger.getOrDefault(o.getId(), List.of()),
                awaiting.getOrDefault(o.getId(), 0L), Optional.ofNullable(orderById.get(o.getOrderId()))));
    }

    @Transactional(readOnly = true)
    public List<ProofQueueItem> proofQueue() {
        OwnerGuard.requireOwner();
        List<PaymentProof> waiting = proofs.findByStatusOrderByCreatedAtAsc(ProofStatus.SUBMITTED);
        Map<Long, PaymentObligation> byId = obligations.findAllById(waiting.stream()
                .map(PaymentProof::getObligationId).distinct().toList()).stream()
                .collect(Collectors.toMap(PaymentObligation::getId, Function.identity()));
        return waiting.stream().map(p -> {
            PaymentObligation o = byId.get(p.getObligationId());
            PaymentSummary s = obligationService.summarize(o);
            StoredFile file = files.findActive(p.getFileId()).orElse(null);
            return new ProofQueueItem(p.getPublicId(), o.getOrderReference(), customerName(o.getOrderId()),
                    p.getAmountReported(), p.getTransactionReference(), p.getPaidOn(), p.getCreatedAt(),
                    file == null ? null : FileStorageService.urlOf(file.getPublicId()),
                    file == null ? null : file.getOriginalName(), s.amountDue(), s.outstanding());
        }).toList();
    }

    @Transactional(readOnly = true)
    public OrderPaymentDetail detail(String orderReference) {
        OwnerGuard.requireOwner();
        OrderSummary order = orders.requireByReference(orderReference);
        Optional<PaymentObligation> obligation = obligations.findByOrderId(order.orderId());
        if (obligation.isEmpty()) {
            return new OrderPaymentDetail(order.reference(), order.status(), order.customerName(),
                    obligationService.summaryForOrder(order.orderId(), order.reference()), null, null, List.of(),
                    List.of(), false, false, false);
        }
        PaymentObligation o = obligation.get();
        List<PaymentTransaction> txs = transactions.findByObligationIdOrderByCreatedAtAsc(o.getId());
        PaymentSummary s = obligationService.summarize(o);
        BigDecimal payments = sum(txs, TransactionKind.PAYMENT);
        BigDecimal refunds = sum(txs, TransactionKind.REFUND);
        boolean open = o.getStatus() != PaymentStatus.CANCELLED;
        boolean owing = open && s.outstanding().signum() > 0;
        return new OrderPaymentDetail(order.reference(), order.status(), order.customerName(), s, payments, refunds,
                proofService.listForOwner(order.orderId()), recording.transactionsForOrder(order.orderId()),
                owing && o.getPaymentMethod() != PaymentMethod.STRIPE,
                owing && o.getPaymentMethod() == PaymentMethod.COD, s.amountPaid().signum() > 0);
    }

    /** The order id behind a reference, for the owner payment commands. */
    @Transactional(readOnly = true)
    public long orderId(String orderReference) {
        return orders.requireByReference(orderReference).orderId();
    }

    private CustomerPaymentRow row(PaymentObligation o, List<PaymentTransaction> txs, long awaiting,
            Optional<OrderSummary> order) {
        BigDecimal paid = sum(txs, TransactionKind.PAYMENT);
        BigDecimal refunded = sum(txs, TransactionKind.REFUND);
        BigDecimal net = OutstandingBalance.netPaid(txs);
        BigDecimal outstanding = o.getStatus() == PaymentStatus.CANCELLED ? BigDecimal.ZERO.setScale(2)
                : OutstandingBalance.outstanding(o.getAmountDue(), net);
        LocalDate last = txs.stream().filter(t -> t.getKind() == TransactionKind.PAYMENT)
                .map(PaymentTransaction::getReceivedOn).max(Comparator.naturalOrder()).orElse(null);
        return new CustomerPaymentRow(o.getOrderReference(), o.getOrderType().name(),
                order.map(OrderSummary::status).orElse(null), order.map(OrderSummary::customerName).orElse(null),
                o.getPaymentMethod(), o.getStatus(), o.getAmountDue(), paid, refunded, outstanding, awaiting, last,
                o.getCreatedAt());
    }

    private String customerName(long orderId) {
        return orders.findById(orderId).map(OrderSummary::customerName).orElse(null);
    }

    static BigDecimal sum(List<PaymentTransaction> txs, TransactionKind kind) {
        return txs.stream().filter(t -> t.getKind() == kind).map(PaymentTransaction::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
    }

    static <E extends Enum<E>> E parse(Class<E> type, String value, String code) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessRuleException(code, "Unknown filter value: " + value);
        }
    }
}
