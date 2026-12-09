package com.apgift.orders.web;

import com.apgift.accounts.security.CurrentUser;
import com.apgift.common.response.PageResponse;
import com.apgift.common.web.ApiPaths;
import com.apgift.finance.api.PaymentContracts.BankTransferInstructions;
import com.apgift.finance.api.PaymentContracts.PaymentSummary;
import com.apgift.finance.api.PaymentContracts.ProofSubmission;
import com.apgift.finance.api.PaymentContracts.ProofView;
import com.apgift.finance.api.PaymentObligationService;
import com.apgift.finance.api.PaymentProofService;
import com.apgift.orders.order.CustomerOrder;
import com.apgift.orders.service.CheckoutService;
import com.apgift.orders.service.OrderQueries;
import com.apgift.orders.service.OrderQueries.Filter;
import com.apgift.orders.web.OrderDtos.CheckoutRequest;
import com.apgift.orders.web.OrderDtos.CheckoutResult;
import com.apgift.orders.web.OrderDtos.OrderListItem;
import com.apgift.orders.web.OrderDtos.OrderView;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Customer order API: checkout, order history (C17) and the order-linked payment routes that Module 7 services
 * back (C08). Signed-in customers only; every lookup is scoped to the caller's own orders.
 */
@RestController
public class OrderController {

    private final CurrentUser currentUser;
    private final CheckoutService checkout;
    private final OrderQueries queries;
    private final PaymentObligationService payments;
    private final PaymentProofService proofs;

    public OrderController(CurrentUser currentUser, CheckoutService checkout, OrderQueries queries,
            PaymentObligationService payments, PaymentProofService proofs) {
        this.currentUser = currentUser;
        this.checkout = checkout;
        this.queries = queries;
        this.payments = payments;
        this.proofs = proofs;
    }

    /** 201 for a new checkout, 200 when the same Idempotency-Key is replayed. */
    @PostMapping(ApiPaths.V1 + "/orders")
    public ResponseEntity<CheckoutResult> placeOrder(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CheckoutRequest request) {
        requireCustomer();
        CheckoutResult result = checkout.checkout(currentUser.id(), idempotencyKey, request);
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(result);
    }

    @GetMapping(ApiPaths.V1 + "/me/orders")
    public PageResponse<OrderListItem> myOrders(@RequestParam(required = false) String q,
            @RequestParam(required = false) String status, @RequestParam(required = false) String type,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) {
        return queries.customerOrders(currentUser.id(), new Filter(q, OrderQueries.statuses(status),
                OrderQueries.type(type), null, null, null, null), page, size);
    }

    @GetMapping(ApiPaths.V1 + "/me/orders/{reference}")
    public OrderView myOrder(@PathVariable String reference) {
        return queries.customerOrder(currentUser.id(), reference);
    }

    // ----- order-linked payment routes (Module 7 services, Module 4 owns the order lookup)

    @GetMapping(ApiPaths.V1 + "/orders/{reference}/payment")
    public PaymentSummary payment(@PathVariable String reference) {
        CustomerOrder o = queries.customerOrderEntity(currentUser.id(), reference);
        return payments.summaryForOrder(o.getId(), o.getReference());
    }

    @GetMapping(ApiPaths.V1 + "/orders/{reference}/payment/bank-transfer")
    public BankTransferInstructions bankTransfer(@PathVariable String reference) {
        CustomerOrder o = queries.customerOrderEntity(currentUser.id(), reference);
        return payments.bankTransferInstructions(o.getId(), currentUser.id());
    }

    @GetMapping(ApiPaths.V1 + "/orders/{reference}/payment-proofs")
    public List<ProofView> paymentProofs(@PathVariable String reference) {
        CustomerOrder o = queries.customerOrderEntity(currentUser.id(), reference);
        return proofs.listForCustomer(o.getId(), currentUser.id());
    }

    @PostMapping(value = ApiPaths.V1 + "/orders/{reference}/payment-proofs",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ProofView> submitPaymentProof(@PathVariable String reference,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestPart("file") MultipartFile file,
            @RequestParam(required = false) BigDecimal amountTransferred,
            @RequestParam(required = false) String transactionReference,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate paymentDate) {
        CustomerOrder o = queries.customerOrderEntity(currentUser.id(), reference);
        ProofView view = proofs.submit(o.getId(), currentUser.id(), file,
                new ProofSubmission(amountTransferred, transactionReference, paymentDate, idempotencyKey));
        return ResponseEntity.status(HttpStatus.CREATED).body(view);
    }

    private void requireCustomer() {
        if (currentUser.isOwner()) {
            throw new com.apgift.common.exception.ApiException(HttpStatus.FORBIDDEN, "CUSTOMER_ONLY",
                    "Only customer accounts can place orders.");
        }
    }
}
