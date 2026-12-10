package com.apgift.finance.web;

import com.apgift.finance.api.PaymentMethod;
import com.apgift.finance.payable.PayoutMethod;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Owner request bodies for Module 7 Part B. Idempotency keys come from the body or the Idempotency-Key header. */
public final class FinanceDtos {

    private FinanceDtos() {
    }

    public record RecordPaymentRequest(PaymentMethod method, BigDecimal amount, LocalDate receivedOn,
            String reference, String notes, String idempotencyKey) {
    }

    public record RemittanceRequest(BigDecimal amountCollected, BigDecimal courierFee, String courierName,
            LocalDate receivedOn, String reference, String notes, String idempotencyKey) {
    }

    public record VerifyProofRequest(BigDecimal amount, LocalDate receivedOn, String notes, String idempotencyKey) {
    }

    public record ReasonRequest(String reason, Long version) {
    }

    public record RefundRequest(PaymentMethod method, BigDecimal amount, LocalDate refundedOn, String reference,
            String reason, String idempotencyKey) {
    }

    public record PayableRequest(BigDecimal amount, LocalDate paidOn, PayoutMethod method, String reference,
            String notes, String idempotencyKey) {
    }

    public record ExpenseRequest(LocalDate expenseDate, Long categoryId, String payee, BigDecimal amount,
            PayoutMethod paymentMethod, String orderReference, String externalReference, String notes,
            Boolean confirmDuplicate, Long version, String reason, String idempotencyKey) {
    }

    public record CategoryRequest(String name, String description, Boolean active, Integer displayOrder,
            Long version) {
    }

    static String key(String body, String header) {
        return body != null && !body.isBlank() ? body : header;
    }
}
