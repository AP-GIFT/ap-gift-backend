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

    /**
     * Ledger row for the owner. kind PAYMENT or REFUND; channel DIRECT or COURIER_REMITTANCE (COD collected and paid
     * over by a courier, courierFee = fee the courier deducted). notes carries the refund reason.
     */
    public record TransactionView(long id, String kind, PaymentMethod method, BigDecimal amount, LocalDate receivedOn,
            String reference, UUID proofId, Instant recordedAt, String channel, String courierName,
            BigDecimal courierFee, String notes) {
    }

    /**
     * Owner verifies a submitted bank receipt. amount defaults to the amount the customer reported; the owner enters
     * the amount actually seen in the bank account when it differs.
     */
    public record VerifyProofCommand(BigDecimal amount, LocalDate receivedOn, String idempotencyKey, String notes) {
    }

    /**
     * Cash on Delivery collected by a courier and remitted to the shop.
     *
     * @param amountCollected gross amount the customer paid the courier (counts against the amount due)
     * @param courierFee      fee the courier kept from the remittance, if any (not a customer payment)
     */
    public record RemittanceCommand(long orderId, BigDecimal amountCollected, BigDecimal courierFee,
            String courierName, LocalDate receivedOn, String reference, String idempotencyKey, String notes) {
    }

    /** Money given back to the customer, recorded manually by the owner after it was paid. Reason is required. */
    public record RefundCommand(long orderId, PaymentMethod method, BigDecimal amount, LocalDate refundedOn,
            String reference, String reason, String idempotencyKey) {
    }
}
