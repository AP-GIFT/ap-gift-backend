package com.apgift.finance.api;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.util.BusinessTime;
import com.apgift.finance.api.PaymentContracts.BankTransferInstructions;
import com.apgift.finance.api.PaymentContracts.ObligationRequest;
import com.apgift.finance.api.PaymentContracts.PaymentSummary;
import com.apgift.finance.payment.OutstandingBalance;
import com.apgift.finance.payment.PaymentObligation;
import com.apgift.finance.payment.PaymentObligationRepository;
import com.apgift.finance.payment.PaymentProofRepository;
import com.apgift.finance.payment.PaymentTransaction;
import com.apgift.finance.payment.PaymentTransactionRepository;
import com.apgift.finance.payment.ProofStatus;
import com.apgift.finance.settings.PaymentSettingsService;
import com.apgift.finance.stripe.StripeAttempts;
import com.apgift.finance.web.PaymentDtos.BankDetails;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Payment obligations for confirmed orders (contract for Module 4 checkout and Module 5 quotation acceptance) and the
 * customer-safe payment state of an order. Order status is never read or changed here.
 */
@Service
public class PaymentObligationService {

    private final PaymentObligationRepository obligations;
    private final PaymentTransactionRepository transactions;
    private final PaymentProofRepository proofs;
    private final PaymentMethodValidator methods;
    private final PaymentSettingsService settings;
    private final AuditLogService audit;
    private final StripeAttempts stripeAttempts;
    private final BusinessTime time;

    public PaymentObligationService(PaymentObligationRepository obligations, PaymentTransactionRepository transactions,
            PaymentProofRepository proofs, PaymentMethodValidator methods, PaymentSettingsService settings,
            AuditLogService audit, StripeAttempts stripeAttempts, BusinessTime time) {
        this.obligations = obligations;
        this.transactions = transactions;
        this.proofs = proofs;
        this.methods = methods;
        this.settings = settings;
        this.audit = audit;
        this.stripeAttempts = stripeAttempts;
        this.time = time;
    }

    /**
     * Creates the obligation for a confirmed order, inside the caller's order-confirmation transaction. Idempotent: the
     * same key with the same order and amount returns the existing obligation; a different key for an order that
     * already has one is refused (409), so an order can never owe twice.
     */
    @Transactional
    public PaymentSummary createForConfirmedOrder(ObligationRequest request) {
        if (request.idempotencyKey() == null || request.idempotencyKey().isBlank()
                || request.idempotencyKey().length() > 100) {
            throw new BusinessRuleException("IDEMPOTENCY_KEY_REQUIRED", "An idempotency key (max 100) is required.");
        }
        if (request.orderReference() == null || request.orderReference().isBlank()) {
            throw new BusinessRuleException("ORDER_REFERENCE_REQUIRED", "The order reference is required.");
        }
        if (request.orderType() == null) {
            throw new BusinessRuleException("ORDER_TYPE_REQUIRED", "The order type is required.");
        }
        BigDecimal total = OutstandingBalance.requireAmount(request.confirmedTotal(), "The confirmed order total");
        PaymentObligation existing = obligations.findByIdempotencyKey(request.idempotencyKey()).orElse(null);
        if (existing != null) {
            if (existing.getOrderId() != request.orderId() || existing.getAmountDue().compareTo(total) != 0
                    || existing.getPaymentMethod() != request.paymentMethod()) {
                throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                        "This idempotency key was already used for a different payment obligation.");
            }
            return summarize(existing);
        }
        if (request.orderType() == OrderType.CUSTOM && !request.quotationAccepted()) {
            throw new BusinessRuleException("QUOTATION_NOT_ACCEPTED",
                    "Payment is not due for a custom order until the customer accepts the final quotation.");
        }
        methods.requireAvailable(request.paymentMethod());
        if (obligations.findByOrderId(request.orderId()).isPresent()) {
            throw new ConflictException("PAYMENT_OBLIGATION_EXISTS", "This order already has a payment obligation.");
        }
        PaymentObligation saved = obligations.saveAndFlush(new PaymentObligation(request.orderId(),
                request.orderReference().trim(), request.customerId(), request.orderType(), request.paymentMethod(),
                total, request.idempotencyKey()));
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("orderReference", saved.getOrderReference());
        details.put("orderType", saved.getOrderType().name());
        details.put("paymentMethod", saved.getPaymentMethod().name());
        details.put("amountDue", saved.getAmountDue().toPlainString());
        audit.record("PAYMENT_OBLIGATION_CREATED", "PAYMENT_OBLIGATION", saved.getId(), details);
        return summarize(saved);
    }

    /** Payment state of one order; NOT_DUE when no obligation exists yet (for example custom order before acceptance). */
    @Transactional(readOnly = true)
    public PaymentSummary summaryForOrder(long orderId, String orderReference) {
        return obligations.findByOrderId(orderId).map(this::summarize).orElseGet(() -> notDue(orderReference));
    }

    /**
     * Order ids whose payment status is {@code status} (Module 4 owner order filter). NOT_DUE orders have no obligation
     * and are not returned; Module 4 filters those by its own unconfirmed state.
     */
    @Transactional(readOnly = true)
    public java.util.Set<Long> orderIdsWithStatus(PaymentStatus status) {
        return new java.util.HashSet<>(obligations.findOrderIdsByStatus(status));
    }

    /** Batch version for order lists (dashboard, My Orders). Orders without an obligation are absent from the map. */
    @Transactional(readOnly = true)
    public Map<Long, PaymentSummary> summariesForOrders(Collection<Long> orderIds) {
        if (orderIds.isEmpty()) {
            return Map.of();
        }
        List<PaymentObligation> list = obligations.findByOrderIdIn(orderIds);
        Map<Long, List<PaymentTransaction>> txByObligation = transactions
                .findByObligationIdIn(list.stream().map(PaymentObligation::getId).toList()).stream()
                .collect(Collectors.groupingBy(PaymentTransaction::getObligationId));
        Map<Long, PaymentSummary> result = new HashMap<>();
        for (PaymentObligation o : list) {
            result.put(o.getOrderId(), summarize(o, txByObligation.getOrDefault(o.getId(), List.of())));
        }
        return result;
    }

    /**
     * Bank details for the customer's own bank-transfer order. Unknown orders and other customers' orders are 404 so
     * nothing is revealed.
     */
    @Transactional(readOnly = true)
    public BankTransferInstructions bankTransferInstructions(long orderId, long customerId) {
        PaymentObligation o = obligations.findByOrderId(orderId).filter(x -> x.getCustomerId() == customerId)
                .orElseThrow(PaymentObligationService::notFound);
        if (o.getPaymentMethod() != PaymentMethod.BANK_TRANSFER) {
            throw new BusinessRuleException("PAYMENT_METHOD_MISMATCH", "This order is not paid by bank transfer.");
        }
        BankDetails bank = settings.bankDetails();
        if (bank == null) {
            throw new BusinessRuleException("BANK_DETAILS_UNAVAILABLE",
                    "Bank details are not available yet. Please contact AP Gift.");
        }
        PaymentSummary s = summarize(o);
        return new BankTransferInstructions(o.getOrderReference(), s.amountDue(), s.outstanding(), s.currency(),
                bank.bankName(), bank.branch(), bank.accountHolder(), bank.accountNumber(), bank.instructions(),
                s.status());
    }

    /**
     * Cancels the obligation when the order is cancelled. Refused while any net payment remains: the owner records
     * the refund first (Module 7 Part B), then the order can be cancelled.
     */
    @Transactional
    public PaymentSummary cancelForOrder(long orderId, String reason) {
        PaymentObligation o = obligations.lockByOrderId(orderId).orElseThrow(PaymentObligationService::notFound);
        if (o.getStatus() == com.apgift.finance.api.PaymentStatus.CANCELLED) {
            return summarize(o);
        }
        if (o.getPaymentMethod() == PaymentMethod.STRIPE && stripeAttempts.active(o.getId())
                .filter(attempt -> attempt.sessionId() != null || time.now().isBefore(attempt.expiresAt())).isPresent()) {
            throw new ConflictException("STRIPE_CHECKOUT_ACTIVE",
                    "A Stripe checkout is still active. Close it in Stripe or wait for its expiration to be verified.");
        }
        // Money already received must be refunded first (Module 7 Part B refunds); a fully refunded order can close.
        if (OutstandingBalance.netPaid(transactions.findByObligationIdOrderByCreatedAtAsc(o.getId())).signum() > 0) {
            throw new ConflictException("PAYMENT_ALREADY_RECORDED",
                    "Payments are already recorded for this order. Record the refund first, then cancel.");
        }
        o.cancel(reason == null || reason.isBlank() ? null : reason.trim());
        obligations.saveAndFlush(o);
        audit.record("PAYMENT_OBLIGATION_CANCELLED", "PAYMENT_OBLIGATION", o.getId(),
                Map.of("orderReference", o.getOrderReference()));
        return summarize(o);
    }

    /** An online order can leave the shop only once its ledger shows the amount was paid. */
    @Transactional
    public void requireStripePaidForDispatch(long orderId) {
        PaymentObligation o = obligations.lockByOrderId(orderId).orElseThrow(PaymentObligationService::notFound);
        if (o.getStatus() != PaymentStatus.PAID) {
            throw new ConflictException("STRIPE_PAYMENT_DUE", "Wait for verified card payment before dispatch or collection.");
        }
    }

    /** Recomputes and stores the derived status after a payment or proof change (caller holds the row lock). */
    void refreshStatus(PaymentObligation o) {
        if (o.getStatus() == PaymentStatus.CANCELLED) {
            return;
        }
        BigDecimal paid = OutstandingBalance.netPaid(transactions.findByObligationIdOrderByCreatedAtAsc(o.getId()));
        o.changeStatus(OutstandingBalance.status(o.getAmountDue(), paid,
                proofs.existsByObligationIdAndStatus(o.getId(), ProofStatus.SUBMITTED)));
        obligations.saveAndFlush(o);
    }

    public PaymentSummary summarize(PaymentObligation o) {
        return summarize(o, transactions.findByObligationIdOrderByCreatedAtAsc(o.getId()));
    }

    private static PaymentSummary summarize(PaymentObligation o, List<PaymentTransaction> txs) {
        BigDecimal paid = OutstandingBalance.netPaid(txs);
        BigDecimal outstanding = o.getStatus() == PaymentStatus.CANCELLED ? BigDecimal.ZERO.setScale(2)
                : OutstandingBalance.outstanding(o.getAmountDue(), paid);
        return new PaymentSummary(o.getOrderReference(), o.getStatus(), o.getPaymentMethod(), o.getAmountDue(), paid,
                outstanding, o.getCurrency(), o.getStatus() == PaymentStatus.AWAITING_VERIFICATION);
    }

    private static PaymentSummary notDue(String orderReference) {
        return new PaymentSummary(orderReference, PaymentStatus.NOT_DUE, null, null, null, null, "LKR", false);
    }

    static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND", "No payment is due for this order.");
    }
}
