package com.apgift.finance.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Stable records exchanged with Module 4 (checkout and orders) and Module 5 (quotation acceptance). Customer-facing
 * records never carry internal financial data (costs, margins, owner notes, other customers' payments).
 */
public final class PaymentContracts {

    private PaymentContracts() {
    }

    /**
     * Module 4 calls {@link PaymentObligationService#createForConfirmedOrder} once an order is confirmed (standard
     * orders at checkout; custom orders only after quotation acceptance, Module 5).
     *
     * @param confirmedTotal   authoritative confirmed order total including the delivery charge, LKR, scale <= 2
     * @param quotationAccepted must be true for CUSTOM orders
     * @param idempotencyKey   stable per order confirmation, for example "order:{orderId}:confirm"
     */
    public record ObligationRequest(long orderId, String orderReference, long customerId, OrderType orderType,
            PaymentMethod paymentMethod, BigDecimal confirmedTotal, boolean quotationAccepted,
            String idempotencyKey) {
    }

    /** Customer-safe payment state of one order. Amounts are null when status is NOT_DUE. */
    public record PaymentSummary(String orderReference, PaymentStatus status, PaymentMethod paymentMethod,
            BigDecimal amountDue, BigDecimal amountPaid, BigDecimal outstanding, String currency,
            boolean proofAwaitingVerification) {
    }

    /** Bank transfer details for the customer's own confirmed order (C08 Bank Transfer Instructions). */
    public record BankTransferInstructions(String orderReference, BigDecimal amountDue, BigDecimal outstanding,
            String currency, String bankName, String branch, String accountHolder, String accountNumber,
            String instructions, PaymentStatus status) {
    }

    /** Customer receipt details (C08 Bank Transfer Receipt). The file goes with it as a multipart part. */
    public record ProofSubmission(BigDecimal amountTransferred, String transactionReference, LocalDate paymentDate,
            String idempotencyKey) {
    }

    /** One submitted receipt. reviewNote is only the rejection reason shown to the customer. */
    public record ProofView(UUID id, BigDecimal amountReported, String transactionReference, LocalDate paymentDate,
            String status, String reviewNote, Instant submittedAt, String fileUrl, String fileName) {
    }

    /**
     * Owner records money received: a verified bank transfer (with proofId) or cash collected on delivery.
     *
     * @param idempotencyKey unique per real-world payment; repeats return the first transaction
     */
    public record RecordPaymentCommand(long orderId, PaymentMethod method, BigDecimal amount, LocalDate receivedOn,
            String reference, UUID proofId, String idempotencyKey, String notes) {
    }

    public record TransactionView(long id, String kind, PaymentMethod method, BigDecimal amount, LocalDate receivedOn,
            String reference, UUID proofId, Instant recordedAt) {
    }
}
