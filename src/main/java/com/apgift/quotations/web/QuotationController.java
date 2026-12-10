package com.apgift.quotations.web;

import com.apgift.accounts.security.CurrentUser;
import com.apgift.common.exception.ApiException;
import com.apgift.common.web.ApiPaths;
import com.apgift.quotations.quotation.QuotationDecisionService;
import com.apgift.quotations.quotation.QuotationDtos.CustomerQuotations;
import com.apgift.quotations.quotation.QuotationDtos.DecisionRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Customer quotation review and decisions (C18). Only the order's own customer gets data; others get 404. */
@RestController
public class QuotationController {

    private final QuotationDecisionService decisions;
    private final CurrentUser currentUser;

    public QuotationController(QuotationDecisionService decisions, CurrentUser currentUser) {
        this.decisions = decisions;
        this.currentUser = currentUser;
    }

    @GetMapping(ApiPaths.V1 + "/orders/{reference}/quotations")
    public CustomerQuotations list(@PathVariable String reference) {
        return decisions.forCustomer(reference, customerId());
    }

    @PostMapping(ApiPaths.V1 + "/quotations/{id}/decision")
    public CustomerQuotations decide(@PathVariable long id, @Valid @RequestBody DecisionRequest request) {
        return decisions.decide(id, request, customerId());
    }

    private long customerId() {
        if (currentUser.isOwner()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CUSTOMER_ONLY",
                    "Quotation decisions are made by the customer.");
        }
        return currentUser.id();
    }
}
