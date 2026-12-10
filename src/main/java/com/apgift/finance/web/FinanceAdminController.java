package com.apgift.finance.web;

import com.apgift.common.response.PageResponse;
import com.apgift.common.web.ApiPaths;
import com.apgift.finance.api.FinancialSummaryService;
import com.apgift.finance.api.FinancialSummaryService.FinancialSummary;
import com.apgift.finance.api.OrderCostingService;
import com.apgift.finance.api.OrderCostingService.OrderCosting;
import com.apgift.finance.api.PaymentContracts.RecordPaymentCommand;
import com.apgift.finance.api.PaymentContracts.RefundCommand;
import com.apgift.finance.api.PaymentContracts.RemittanceCommand;
import com.apgift.finance.api.PaymentContracts.TransactionView;
import com.apgift.finance.api.PaymentContracts.VerifyProofCommand;
import com.apgift.finance.api.PaymentRecordingService;
import com.apgift.finance.owner.CustomerPaymentAdminService;
import com.apgift.finance.owner.CustomerPaymentAdminService.CustomerPaymentRow;
import com.apgift.finance.owner.CustomerPaymentAdminService.OrderPaymentDetail;
import com.apgift.finance.owner.CustomerPaymentAdminService.ProofQueueItem;
import com.apgift.finance.payable.PayableService;
import com.apgift.finance.payable.PayableService.PayCommand;
import com.apgift.finance.payable.PayableService.Payable;
import com.apgift.finance.payable.PayableService.PayableDetail;
import com.apgift.finance.payable.PayableService.PayableView;
import com.apgift.finance.web.FinanceDtos.PayableRequest;
import com.apgift.finance.web.FinanceDtos.ReasonRequest;
import com.apgift.finance.web.FinanceDtos.RecordPaymentRequest;
import com.apgift.finance.web.FinanceDtos.RefundRequest;
import com.apgift.finance.web.FinanceDtos.RemittanceRequest;
import com.apgift.finance.web.FinanceDtos.VerifyProofRequest;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Owner finance API (A10 Payments, embedded A04/A05 payment and costing panels, finance summary). /admin/** is
 * OWNER-only in SecurityConfig and every service checks the owner again.
 */
@RestController
public class FinanceAdminController {

    private static final String KEY = "Idempotency-Key";

    private final CustomerPaymentAdminService customers;
    private final PaymentRecordingService recording;
    private final PayableService payables;
    private final OrderCostingService costing;
    private final FinancialSummaryService summaries;

    public FinanceAdminController(CustomerPaymentAdminService customers, PaymentRecordingService recording,
            PayableService payables, OrderCostingService costing, FinancialSummaryService summaries) {
        this.customers = customers;
        this.recording = recording;
        this.payables = payables;
        this.costing = costing;
        this.summaries = summaries;
    }

    // ----- customer payments

    @GetMapping(ApiPaths.ADMIN + "/payments/customers")
    public PageResponse<CustomerPaymentRow> customerPayments(@RequestParam(required = false) String status,
            @RequestParam(required = false) String method, @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return customers.list(status, method, q, page, size);
    }

    @GetMapping(ApiPaths.ADMIN + "/payments/proofs")
    public List<ProofQueueItem> proofQueue() {
        return customers.proofQueue();
    }

    @GetMapping(ApiPaths.ADMIN + "/orders/{reference}/payments")
    public OrderPaymentDetail orderPayments(@PathVariable String reference) {
        return customers.detail(reference);
    }

    @PostMapping(ApiPaths.ADMIN + "/orders/{reference}/payments")
    public TransactionView recordPayment(@PathVariable String reference, @RequestBody RecordPaymentRequest r,
            @RequestHeader(value = KEY, required = false) String key) {
        return recording.recordPayment(new RecordPaymentCommand(customers.orderId(reference), r.method(), r.amount(),
                r.receivedOn(), r.reference(), null, FinanceDtos.key(r.idempotencyKey(), key), r.notes()));
    }

    @PostMapping(ApiPaths.ADMIN + "/orders/{reference}/payments/remittance")
    public TransactionView recordRemittance(@PathVariable String reference, @RequestBody RemittanceRequest r,
            @RequestHeader(value = KEY, required = false) String key) {
        return recording.recordCourierRemittance(new RemittanceCommand(customers.orderId(reference),
                r.amountCollected(), r.courierFee(), r.courierName(), r.receivedOn(), r.reference(),
                FinanceDtos.key(r.idempotencyKey(), key), r.notes()));
    }

    @PostMapping(ApiPaths.ADMIN + "/orders/{reference}/payment-proofs/{proofId}/verify")
    public TransactionView verifyProof(@PathVariable String reference, @PathVariable UUID proofId,
            @RequestBody(required = false) VerifyProofRequest r,
            @RequestHeader(value = KEY, required = false) String key) {
        VerifyProofRequest body = r == null ? new VerifyProofRequest(null, null, null, null) : r;
        return recording.verifyProof(customers.orderId(reference), proofId, new VerifyProofCommand(body.amount(),
                body.receivedOn(), FinanceDtos.key(body.idempotencyKey(), key), body.notes()));
    }

    @PostMapping(ApiPaths.ADMIN + "/orders/{reference}/payment-proofs/{proofId}/reject")
    public OrderPaymentDetail rejectProof(@PathVariable String reference, @PathVariable UUID proofId,
            @RequestBody ReasonRequest r) {
        recording.rejectProof(customers.orderId(reference), proofId, r.reason());
        return customers.detail(reference);
    }

    @PostMapping(ApiPaths.ADMIN + "/orders/{reference}/refunds")
    public TransactionView refund(@PathVariable String reference, @RequestBody RefundRequest r,
            @RequestHeader(value = KEY, required = false) String key) {
        return recording.recordRefund(new RefundCommand(customers.orderId(reference), r.method(), r.amount(),
                r.refundedOn(), r.reference(), r.reason(), FinanceDtos.key(r.idempotencyKey(), key)));
    }

    // ----- costing and summaries

    @GetMapping(ApiPaths.ADMIN + "/orders/{reference}/costing")
    public OrderCosting orderCosting(@PathVariable String reference) {
        return costing.costingForReference(reference);
    }

    @GetMapping(ApiPaths.ADMIN + "/finance/summary")
    public FinancialSummary summary(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return summaries.summary(from, to);
    }

    // ----- supplier and service provider payments

    @GetMapping(ApiPaths.ADMIN + "/payables/suppliers")
    public List<Payable> supplierPayables(@RequestParam(required = false) String status,
            @RequestParam(required = false) Long supplierId, @RequestParam(required = false) String q) {
        return payables.supplierPayables(status, supplierId, q);
    }

    @GetMapping(ApiPaths.ADMIN + "/payables/suppliers/{purchaseId}")
    public PayableDetail supplierPayable(@PathVariable long purchaseId) {
        return payables.supplierPayable(purchaseId);
    }

    @PostMapping(ApiPaths.ADMIN + "/payables/suppliers/{purchaseId}/payments")
    public ResponseEntity<PayableView> paySupplier(@PathVariable long purchaseId, @RequestBody PayableRequest r,
            @RequestHeader(value = KEY, required = false) String key) {
        return ResponseEntity.status(201).body(payables.paySupplier(purchaseId, command(r, key)));
    }

    @GetMapping(ApiPaths.ADMIN + "/payables/providers")
    public List<Payable> providerPayables(@RequestParam(required = false) String status,
            @RequestParam(required = false) Long providerId, @RequestParam(required = false) String q) {
        return payables.providerPayables(status, providerId, q);
    }

    @GetMapping(ApiPaths.ADMIN + "/payables/providers/{jobId}")
    public PayableDetail providerPayable(@PathVariable long jobId) {
        return payables.providerPayable(jobId);
    }

    @PostMapping(ApiPaths.ADMIN + "/payables/providers/{jobId}/payments")
    public ResponseEntity<PayableView> payProvider(@PathVariable long jobId, @RequestBody PayableRequest r,
            @RequestHeader(value = KEY, required = false) String key) {
        return ResponseEntity.status(201).body(payables.payProvider(jobId, command(r, key)));
    }

    @PostMapping(ApiPaths.ADMIN + "/payables/payments/{paymentId}/void")
    public PayableView voidPayable(@PathVariable long paymentId, @RequestBody ReasonRequest r) {
        return payables.voidPayment(paymentId, r.reason());
    }

    private static PayCommand command(PayableRequest r, String key) {
        return new PayCommand(r.amount(), r.paidOn(), r.method(), r.reference(), r.notes(),
                FinanceDtos.key(r.idempotencyKey(), key));
    }
}
