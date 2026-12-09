package com.apgift.finance.api;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.files.FileStorageService;
import com.apgift.common.files.StoredFile;
import com.apgift.common.util.BusinessTime;
import com.apgift.finance.api.PaymentContracts.ProofSubmission;
import com.apgift.finance.api.PaymentContracts.ProofView;
import com.apgift.finance.payment.OutstandingBalance;
import com.apgift.finance.payment.PaymentObligation;
import com.apgift.finance.payment.PaymentObligationRepository;
import com.apgift.finance.payment.PaymentProof;
import com.apgift.finance.payment.PaymentProofRepository;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Bank transfer receipts (C08 Bank Transfer Receipt / Awaiting Verification). Submitting a receipt moves the payment
 * to AWAITING_VERIFICATION; it never marks the order paid. Module 4 exposes this as
 * {@code POST /api/v1/orders/{orderReference}/payment-proofs} for the signed-in customer.
 */
@Service
public class PaymentProofService {

    private final PaymentObligationRepository obligations;
    private final PaymentProofRepository proofs;
    private final PaymentObligationService obligationService;
    private final FileStorageService files;
    private final BusinessTime businessTime;
    private final AuditLogService audit;

    public PaymentProofService(PaymentObligationRepository obligations, PaymentProofRepository proofs,
            PaymentObligationService obligationService, FileStorageService files, BusinessTime businessTime,
            AuditLogService audit) {
        this.obligations = obligations;
        this.proofs = proofs;
        this.obligationService = obligationService;
        this.files = files;
        this.businessTime = businessTime;
        this.audit = audit;
    }

    /**
     * Stores a receipt for the customer's own bank-transfer order. Idempotent on the key: a retried upload returns the
     * first proof without storing the file again.
     */
    @Transactional
    public ProofView submit(long orderId, long customerId, MultipartFile receipt, ProofSubmission submission) {
        String key = submission.idempotencyKey();
        if (key == null || key.isBlank() || key.length() > 100) {
            throw new BusinessRuleException("IDEMPOTENCY_KEY_REQUIRED", "An idempotency key (max 100) is required.");
        }
        PaymentObligation o = obligations.lockByOrderId(orderId).filter(x -> x.getCustomerId() == customerId)
                .orElseThrow(PaymentObligationService::notFound);
        PaymentProof repeated = proofs.findByIdempotencyKey(key).orElse(null);
        if (repeated != null) {
            if (!repeated.getObligationId().equals(o.getId())) {
                throw new ConflictException("IDEMPOTENCY_KEY_REUSED", "This upload key was already used.");
            }
            return toView(repeated);
        }
        if (o.getPaymentMethod() != PaymentMethod.BANK_TRANSFER) {
            throw new BusinessRuleException("PAYMENT_METHOD_MISMATCH",
                    "Receipts are only needed for orders paid by bank transfer.");
        }
        if (o.getStatus() == PaymentStatus.PAID || o.getStatus() == PaymentStatus.CANCELLED) {
            throw new ConflictException("PAYMENT_NOT_OPEN", o.getStatus() == PaymentStatus.PAID
                    ? "This order is already fully paid." : "This order's payment was cancelled.");
        }
        BigDecimal amount = OutstandingBalance.requireAmount(submission.amountTransferred(), "Amount transferred");
        String reference = submission.transactionReference() == null ? ""
                : submission.transactionReference().trim();
        if (reference.isEmpty() || reference.length() > 100) {
            throw new BusinessRuleException("TRANSACTION_REFERENCE_REQUIRED",
                    "Enter the transaction reference from your bank (up to 100 characters).");
        }
        if (submission.paymentDate() == null || submission.paymentDate().isAfter(businessTime.today())) {
            throw new BusinessRuleException("PAYMENT_DATE_INVALID", "Enter the date of the transfer (not in the future).");
        }
        if (proofs.referenceInUse(o.getId(), reference)) {
            throw new ConflictException("DUPLICATE_PAYMENT_PROOF",
                    "A receipt with this transaction reference was already submitted for this order.");
        }
        StoredFile file = files.store(receipt, FinanceUploads.PAYMENT_RECEIPT, customerId);
        PaymentProof saved = proofs.saveAndFlush(new PaymentProof(o.getId(), file.getId(), customerId, amount,
                reference, submission.paymentDate(), key));
        obligationService.refreshStatus(o);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("orderReference", o.getOrderReference());
        details.put("amountReported", amount.toPlainString());
        audit.record("PAYMENT_PROOF_SUBMITTED", "PAYMENT_PROOF", saved.getPublicId(), details);
        return toView(saved);
    }

    /** The customer's receipts for their own order, newest first. */
    @Transactional(readOnly = true)
    public List<ProofView> listForCustomer(long orderId, long customerId) {
        PaymentObligation o = obligations.findByOrderId(orderId).filter(x -> x.getCustomerId() == customerId)
                .orElseThrow(PaymentObligationService::notFound);
        return proofs.findByObligationIdOrderByCreatedAtDesc(o.getId()).stream().map(this::toView).toList();
    }

    /** All receipts of an order for the owner review screen (Module 7 Part B). */
    @Transactional(readOnly = true)
    public List<ProofView> listForOwner(long orderId) {
        OwnerGuard.requireOwner();
        PaymentObligation o = obligations.findByOrderId(orderId).orElseThrow(PaymentObligationService::notFound);
        return proofs.findByObligationIdOrderByCreatedAtDesc(o.getId()).stream().map(this::toView).toList();
    }

    ProofView toView(PaymentProof p) {
        StoredFile file = files.findActive(p.getFileId()).orElse(null);
        return new ProofView(p.getPublicId(), p.getAmountReported(), p.getTransactionReference(), p.getPaidOn(),
                p.getStatus().name(), p.getStatus().name().equals("REJECTED") ? p.getReviewNote() : null,
                p.getCreatedAt(), file == null ? null : FileStorageService.urlOf(file.getPublicId()),
                file == null ? null : file.getOriginalName());
    }
}
