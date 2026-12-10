package com.apgift.finance.api;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.audit.AuditLogService.Actor;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.util.BusinessTime;
import com.apgift.finance.api.PaymentContracts.RecordPaymentCommand;
import com.apgift.finance.api.PaymentContracts.RefundCommand;
import com.apgift.finance.api.PaymentContracts.RemittanceCommand;
import com.apgift.finance.api.PaymentContracts.TransactionView;
import com.apgift.finance.api.PaymentContracts.VerifyProofCommand;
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
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owner-only customer payment ledger: money received (verified bank transfer, cash on delivery, courier remittance),
 * receipt rejection and manual refunds.
 *
 * <p>Duplicate protection: the obligation row is locked, the idempotency key and the proof id are unique in the
 * ledger, a reviewed receipt cannot be reviewed again, an amount above the outstanding balance is refused and a refund
 * above the net amount paid is refused.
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

    /** Records money received directly (cash on delivery handed to the shop, or a bank transfer with or without a proof). */
    @Transactional
    public TransactionView recordPayment(RecordPaymentCommand command) {
        Actor owner = OwnerGuard.requireOwner();
        String key = requireKey(command.idempotencyKey());
        PaymentObligation o = obligations.lockByOrderId(command.orderId())
                .orElseThrow(PaymentObligationService::notFound);
        if (command.method() == PaymentMethod.STRIPE || o.getPaymentMethod() == PaymentMethod.STRIPE) {
            throw new BusinessRuleException("STRIPE_VERIFICATION_REQUIRED", "Card payments are verified by Stripe.");
        }
        BigDecimal amount = OutstandingBalance.requireAmount(command.amount(), "The payment amount");
        PaymentTransaction repeated = repeatOf(key, o, amount, TransactionKind.PAYMENT);
        if (repeated != null) {
            return toView(repeated);
        }
        if (command.method() == null) {
            throw new BusinessRuleException("PAYMENT_METHOD_REQUIRED", "Choose how the payment was received.");
        }
        requireOpen(o);
        requireDate(command.receivedOn(), "the date received");
        PaymentProof proof = null;
        if (command.proofId() != null) {
            if (command.method() != PaymentMethod.BANK_TRANSFER) {
                throw new BusinessRuleException("PAYMENT_METHOD_MISMATCH", "Receipts belong to bank transfers.");
            }
            proof = submittedProof(o, command.proofId());
        }
        requireWithinOutstanding(o, amount);
        String reference = trim(command.reference());
        if (reference == null && proof != null) {
            reference = proof.getTransactionReference();
        }
        PaymentTransaction saved = transactions.saveAndFlush(new PaymentTransaction(o.getId(), TransactionKind.PAYMENT,
                command.method(), amount, command.receivedOn(), reference, proof == null ? null : proof.getId(), key,
                owner.userId(), trim(command.notes()), businessTime.now()));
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
        return toView(saved);
    }

    /**
     * Verifies a submitted bank receipt: records the verified amount (default: the amount the customer reported) as a
     * bank transfer payment and marks the receipt VERIFIED. A second verification of the same receipt is refused, so
     * it can never create a second payment.
     */
    @Transactional
    public TransactionView verifyProof(long orderId, UUID proofId, VerifyProofCommand command) {
        OwnerGuard.requireOwner();
        PaymentObligation o = obligations.lockByOrderId(orderId).orElseThrow(PaymentObligationService::notFound);
        PaymentProof proof = proofs.findByPublicId(proofId).filter(p -> p.getObligationId().equals(o.getId()))
                .orElseThrow(PaymentRecordingService::proofNotFound);
        BigDecimal amount = command.amount() == null ? proof.getAmountReported() : command.amount();
        String key = command.idempotencyKey() == null || command.idempotencyKey().isBlank()
                ? "proof-verify:" + proof.getPublicId() : command.idempotencyKey();
        LocalDate receivedOn = command.receivedOn() == null ? proof.getPaidOn() : command.receivedOn();
        return recordPayment(new RecordPaymentCommand(orderId, PaymentMethod.BANK_TRANSFER, amount, receivedOn, null,
                proofId, key, command.notes()));
    }

    /**
     * Records Cash on Delivery collected by a courier. The gross amount the customer paid counts against the amount
     * due; the courier fee kept from the remittance is stored with it (never as a customer payment).
     */
    @Transactional
    public TransactionView recordCourierRemittance(RemittanceCommand command) {
        Actor owner = OwnerGuard.requireOwner();
        String key = requireKey(command.idempotencyKey());
        PaymentObligation o = obligations.lockByOrderId(command.orderId())
                .orElseThrow(PaymentObligationService::notFound);
        BigDecimal amount = OutstandingBalance.requireAmount(command.amountCollected(), "The amount collected");
        PaymentTransaction repeated = repeatOf(key, o, amount, TransactionKind.PAYMENT);
        if (repeated != null) {
            return toView(repeated);
        }
        requireOpen(o);
        if (o.getPaymentMethod() != PaymentMethod.COD) {
            throw new BusinessRuleException("PAYMENT_METHOD_MISMATCH",
                    "Courier remittances are only for Cash on Delivery orders.");
        }
        String courier = trim(command.courierName());
        if (courier == null || courier.length() > 100) {
            throw new BusinessRuleException("COURIER_REQUIRED", "Enter the courier name (up to 100 characters).");
        }
        BigDecimal fee = null;
        if (command.courierFee() != null && command.courierFee().signum() != 0) {
            fee = OutstandingBalance.requireAmount(command.courierFee(), "The courier fee");
            if (fee.compareTo(amount) > 0) {
                throw new BusinessRuleException("COURIER_FEE_TOO_HIGH",
                        "The courier fee cannot be more than the amount collected.");
            }
        }
        requireDate(command.receivedOn(), "the date the remittance was received");
        requireWithinOutstanding(o, amount);
        PaymentTransaction saved = transactions.saveAndFlush(PaymentTransaction.courierRemittance(o.getId(), amount,
                command.receivedOn(), trim(command.reference()), key, owner.userId(), trim(command.notes()),
                businessTime.now(), courier, fee));
        obligationService.refreshStatus(o);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("orderReference", o.getOrderReference());
        details.put("amountCollected", amount.toPlainString());
        details.put("courier", courier);
        details.put("courierFee", fee == null ? null : fee.toPlainString());
        audit.record("COURIER_REMITTANCE_RECORDED", "PAYMENT_TRANSACTION", saved.getId(), details);
        return toView(saved);
    }

    /**
     * Records a refund already given to the customer. The
     * refund cannot exceed the net amount paid; the outstanding balance follows the rule due - (payments - refunds).
     */
    @Transactional
    public TransactionView recordRefund(RefundCommand command) {
        Actor owner = OwnerGuard.requireOwner();
        String key = requireKey(command.idempotencyKey());
        PaymentObligation o = obligations.lockByOrderId(command.orderId())
                .orElseThrow(PaymentObligationService::notFound);
        BigDecimal amount = OutstandingBalance.requireAmount(command.amount(), "The refund amount");
        PaymentTransaction repeated = repeatOf(key, o, amount, TransactionKind.REFUND);
        if (repeated != null) {
            if (repeated.getPaymentMethod() == PaymentMethod.STRIPE
                    && (command.method() != PaymentMethod.STRIPE
                    || !java.util.Objects.equals(repeated.getReference(), trim(command.reference())))) {
                throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                        "This idempotency key was already used for a different refund.");
            }
            return toView(repeated);
        }
        if (command.method() == null) {
            throw new BusinessRuleException("PAYMENT_METHOD_REQUIRED", "Choose how the refund was paid.");
        }
        String reference = trim(command.reference());
        if (o.getPaymentMethod() == PaymentMethod.STRIPE || command.method() == PaymentMethod.STRIPE) {
            if (o.getPaymentMethod() != command.method() || reference == null
                    || !reference.matches("re_[A-Za-z0-9]{1,97}")) {
                throw new BusinessRuleException("STRIPE_REFUND_REFERENCE_REQUIRED",
                        "Record the completed sandbox refund using its Stripe refund ID.");
            }
            if (transactions.existsByPaymentMethodAndKindAndReference(PaymentMethod.STRIPE, TransactionKind.REFUND,
                    reference)) {
                throw new ConflictException("STRIPE_REFUND_ALREADY_RECORDED", "This Stripe refund is already recorded.");
            }
        }
        String reason = trim(command.reason());
        if (reason == null || reason.length() > 300) {
            throw new BusinessRuleException("REFUND_REASON_REQUIRED", "Give the refund reason (up to 300 characters).");
        }
        requireDate(command.refundedOn(), "the refund date");
        BigDecimal paid = OutstandingBalance.netPaid(transactions.findByObligationIdOrderByCreatedAtAsc(o.getId()));
        if (amount.compareTo(paid) > 0) {
            throw new ConflictException("REFUND_EXCEEDS_PAID",
                    "The refund is more than the net amount paid (LKR " + paid.toPlainString() + ").");
        }
        PaymentTransaction saved = transactions.saveAndFlush(new PaymentTransaction(o.getId(), TransactionKind.REFUND,
                command.method(), amount, command.refundedOn(), reference, null, key, owner.userId(),
                reason, businessTime.now()));
        obligationService.refreshStatus(o);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("orderReference", o.getOrderReference());
        details.put("method", command.method().name());
        details.put("amount", amount.toPlainString());
        details.put("reason", reason);
        audit.record("PAYMENT_REFUND_RECORDED", "PAYMENT_TRANSACTION", saved.getId(), details);
        return toView(saved);
    }

    /** Rejects a submitted receipt with a reason the customer can read. Records no payment. */
    @Transactional
    public void rejectProof(long orderId, UUID proofId, String reason) {
        Actor owner = OwnerGuard.requireOwner();
        if (reason == null || reason.isBlank() || reason.length() > 300) {
            throw new BusinessRuleException("REJECTION_REASON_REQUIRED", "Give a reason (up to 300 characters).");
        }
        PaymentObligation o = obligations.lockByOrderId(orderId).orElseThrow(PaymentObligationService::notFound);
        PaymentProof proof = submittedProof(o, proofId);
        proof.reject(owner.userId(), businessTime.now(), reason.trim());
        proofs.saveAndFlush(proof);
        obligationService.refreshStatus(o);
        audit.record("PAYMENT_PROOF_REJECTED", "PAYMENT_PROOF", proof.getPublicId(),
                Map.of("orderReference", o.getOrderReference()));
    }

    /** Owner ledger view of one order, oldest first. */
    @Transactional(readOnly = true)
    public List<TransactionView> transactionsForOrder(long orderId) {
        OwnerGuard.requireOwner();
        PaymentObligation o = obligations.findByOrderId(orderId).orElseThrow(PaymentObligationService::notFound);
        return transactions.findByObligationIdOrderByCreatedAtAsc(o.getId()).stream().map(this::toView).toList();
    }

    private PaymentTransaction repeatOf(String key, PaymentObligation o, BigDecimal amount, TransactionKind kind) {
        PaymentTransaction repeated = transactions.findByIdempotencyKey(key).orElse(null);
        if (repeated == null) {
            return null;
        }
        if (!repeated.getObligationId().equals(o.getId()) || repeated.getAmount().compareTo(amount) != 0
                || repeated.getKind() != kind) {
            throw new ConflictException("IDEMPOTENCY_KEY_REUSED",
                    "This idempotency key was already used for a different payment.");
        }
        return repeated;
    }

    private PaymentProof submittedProof(PaymentObligation o, UUID proofId) {
        PaymentProof proof = proofs.findByPublicId(proofId).filter(p -> p.getObligationId().equals(o.getId()))
                .orElseThrow(PaymentRecordingService::proofNotFound);
        if (proof.getStatus() != ProofStatus.SUBMITTED) {
            throw new ConflictException("PAYMENT_PROOF_ALREADY_REVIEWED", "This receipt was already reviewed.");
        }
        return proof;
    }

    private void requireWithinOutstanding(PaymentObligation o, BigDecimal amount) {
        BigDecimal paid = OutstandingBalance.netPaid(transactions.findByObligationIdOrderByCreatedAtAsc(o.getId()));
        BigDecimal outstanding = OutstandingBalance.outstanding(o.getAmountDue(), paid);
        if (amount.compareTo(outstanding) > 0) {
            throw new ConflictException("PAYMENT_EXCEEDS_OUTSTANDING",
                    "The amount is more than the outstanding balance of LKR " + outstanding.toPlainString() + ".");
        }
    }

    private static void requireOpen(PaymentObligation o) {
        if (o.getStatus() == PaymentStatus.CANCELLED) {
            throw new ConflictException("PAYMENT_NOT_OPEN", "This order's payment was cancelled.");
        }
    }

    private void requireDate(LocalDate date, String what) {
        if (date == null || date.isAfter(businessTime.today())) {
            throw new BusinessRuleException("PAYMENT_DATE_INVALID", "Enter " + what + " (not in the future).");
        }
    }

    private static String requireKey(String key) {
        if (key == null || key.isBlank() || key.length() > 100) {
            throw new BusinessRuleException("IDEMPOTENCY_KEY_REQUIRED", "An idempotency key (max 100) is required.");
        }
        if (key.startsWith("stripe-capture:")) {
            throw new BusinessRuleException("IDEMPOTENCY_KEY_RESERVED", "Choose a different idempotency key.");
        }
        return key;
    }

    private static String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static ApiException proofNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "PAYMENT_PROOF_NOT_FOUND", "Receipt not found for this order.");
    }

    TransactionView toView(PaymentTransaction t) {
        UUID proof = t.getProofId() == null ? null
                : proofs.findById(t.getProofId()).map(PaymentProof::getPublicId).orElse(null);
        return new TransactionView(t.getId(), t.getKind().name(), t.getPaymentMethod(), t.getAmount(),
                t.getReceivedOn(), t.getReference(), proof, t.getCreatedAt(), t.getChannel().name(),
                t.getCourierName(), t.getCourierFee(), t.getNotes());
    }
}
