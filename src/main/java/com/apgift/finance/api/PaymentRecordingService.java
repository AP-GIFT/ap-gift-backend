package com.apgift.finance.api;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.audit.AuditLogService.Actor;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.util.BusinessTime;
import com.apgift.finance.api.PaymentContracts.RecordPaymentCommand;
import com.apgift.finance.api.PaymentContracts.TransactionView;
import com.apgift.finance.payment.OutstandingBalance;
import com.apgift.finance.payment.PaymentObligation;
import com.apgift.finance.payment.PaymentObligationRepository;
import com.apgift.finance.payment.PaymentProof;
import com.apgift.finance.payment.PaymentProofRepository;
import com.apgift.finance.payment.PaymentTransaction;
import com.apgift.finance.payment.PaymentTransactionRepository;
import com.apgift.finance.payment.ProofStatus;
import com.apgift.finance.payment.TransactionKind;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Payment transaction foundations: owner-only recording of money received (verified bank transfer or cash collected
 * on delivery) and receipt rejection. The owner payment screens that call this arrive in Module 7 Part B.
 *
 * <p>Duplicate protection: the obligation row is locked, the idempotency key and the proof id are unique in the
 * ledger, and an amount above the outstanding balance is refused.
 */
@Service
public class PaymentRecordingService {

    private final PaymentObligationRepository obligations;
    private final PaymentTransactionRepository transactions;
    private final PaymentProofRepository proofs;
    private final PaymentObligationService obligationService;
    private final BusinessTime businessTime;
    private final AuditLogService audit;

    public PaymentRecordingService(PaymentObligationRepository obligations, PaymentTransactionRepository transactions,
            PaymentProofRepository proofs, PaymentObligationService obligationService, BusinessTime businessTime,
            AuditLogService audit) {
        this.obligations = obligations;
        this.transactions = transactions;
        this.proofs = proofs;
        this.obligationService = obligationService;
        this.businessTime = businessTime;
        this.audit = audit;
    }

    @Transactional
    public TransactionView recordPayment(RecordPaymentCommand command) {
        Actor owner = OwnerGuard.requireOwner();
        String key = command.idempotencyKey();
        if (key == null || key.isBlank() || key.length() > 100) {
            throw new BusinessRuleException("IDEMPOTENCY_KEY_REQUIRED", "An idempotency key (max 100) is required.");
        }
        PaymentObligation o = obligations.lockByOrderId(command.orderId())
                .orElseThrow(PaymentObligationService::notFound);
        BigDecimal amount = OutstandingBalance.requireAmount(command.amount(), "The payment amount");
        PaymentTransaction repeated = transactions.findByIdempotencyKey(key).orElse(null);
        if (repeated != null) {
            if (!repeated.getObligationId().equals(o.getId()) || repeated.getAmount().compareTo(amount) != 0) {
                throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                        "This idempotency key was already used for a different payment.");
            }
            return toView(repeated, null);
        }
        if (command.method() == null) {
            throw new BusinessRuleException("PAYMENT_METHOD_REQUIRED", "Choose how the payment was received.");
        }
        if (o.getStatus() == PaymentStatus.CANCELLED) {
            throw new ConflictException("PAYMENT_NOT_OPEN", "This order's payment was cancelled.");
        }
        if (command.receivedOn() == null || command.receivedOn().isAfter(businessTime.today())) {
            throw new BusinessRuleException("PAYMENT_DATE_INVALID", "Enter the date received (not in the future).");
        }
        PaymentProof proof = null;
        if (command.proofId() != null) {
            if (command.method() != PaymentMethod.BANK_TRANSFER) {
                throw new BusinessRuleException("PAYMENT_METHOD_MISMATCH", "Receipts belong to bank transfers.");
            }
            proof = proofs.findByPublicId(command.proofId()).filter(p -> p.getObligationId().equals(o.getId()))
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PAYMENT_PROOF_NOT_FOUND",
                            "Receipt not found for this order."));
            if (proof.getStatus() != ProofStatus.SUBMITTED) {
                throw new ConflictException("PAYMENT_PROOF_ALREADY_REVIEWED", "This receipt was already reviewed.");
            }
        }
        BigDecimal paid = OutstandingBalance.netPaid(transactions.findByObligationIdOrderByCreatedAtAsc(o.getId()));
        BigDecimal outstanding = OutstandingBalance.outstanding(o.getAmountDue(), paid);
        if (amount.compareTo(outstanding) > 0) {
            throw new ConflictException("PAYMENT_EXCEEDS_OUTSTANDING",
                    "The amount is more than the outstanding balance of LKR " + outstanding.toPlainString() + ".");
        }
        String reference = command.reference() == null || command.reference().isBlank() ? null
                : command.reference().trim();
        if (reference == null && proof != null) {
            reference = proof.getTransactionReference();
        }
        PaymentTransaction saved = transactions.saveAndFlush(new PaymentTransaction(o.getId(), TransactionKind.PAYMENT,
                command.method(), amount, command.receivedOn(), reference, proof == null ? null : proof.getId(), key,
                owner.userId(), command.notes() == null || command.notes().isBlank() ? null : command.notes().trim(),
                businessTime.now()));
        if (proof != null) {
            proof.verify(owner.userId(), businessTime.now());
            proofs.saveAndFlush(proof);
        }
        obligationService.refreshStatus(o);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("orderReference", o.getOrderReference());
        details.put("method", command.method().name());
        details.put("amount", amount.toPlainString());
        details.put("proofVerified", proof != null);
        audit.record("PAYMENT_RECORDED", "PAYMENT_TRANSACTION", saved.getId(), details);
        return toView(saved, command.proofId());
    }

    /** Rejects a submitted receipt with a reason the customer can read. Records no payment. */
    @Transactional
    public void rejectProof(long orderId, UUID proofId, String reason) {
        Actor owner = OwnerGuard.requireOwner();
        if (reason == null || reason.isBlank() || reason.length() > 300) {
            throw new BusinessRuleException("REJECTION_REASON_REQUIRED", "Give a reason (up to 300 characters).");
        }
        PaymentObligation o = obligations.lockByOrderId(orderId).orElseThrow(PaymentObligationService::notFound);
        PaymentProof proof = proofs.findByPublicId(proofId).filter(p -> p.getObligationId().equals(o.getId()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PAYMENT_PROOF_NOT_FOUND",
                        "Receipt not found for this order."));
        if (proof.getStatus() != ProofStatus.SUBMITTED) {
            throw new ConflictException("PAYMENT_PROOF_ALREADY_REVIEWED", "This receipt was already reviewed.");
        }
        proof.reject(owner.userId(), businessTime.now(), reason.trim());
        proofs.saveAndFlush(proof);
        obligationService.refreshStatus(o);
        audit.record("PAYMENT_PROOF_REJECTED", "PAYMENT_PROOF", proof.getPublicId(),
                Map.of("orderReference", o.getOrderReference()));
    }

    /** Owner ledger view of one order. */
    @Transactional(readOnly = true)
    public List<TransactionView> transactionsForOrder(long orderId) {
        OwnerGuard.requireOwner();
        PaymentObligation o = obligations.findByOrderId(orderId).orElseThrow(PaymentObligationService::notFound);
        return transactions.findByObligationIdOrderByCreatedAtAsc(o.getId()).stream()
                .map(t -> toView(t, null)).toList();
    }

    private TransactionView toView(PaymentTransaction t, UUID proofId) {
        UUID proof = proofId;
        if (proof == null && t.getProofId() != null) {
            proof = proofs.findById(t.getProofId()).map(PaymentProof::getPublicId).orElse(null);
        }
        return new TransactionView(t.getId(), t.getKind().name(), t.getPaymentMethod(), t.getAmount(),
                t.getReceivedOn(), t.getReference(), proof, t.getCreatedAt());
    }
}
