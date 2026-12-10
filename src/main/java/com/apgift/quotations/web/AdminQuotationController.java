package com.apgift.quotations.web;

import com.apgift.accounts.security.CurrentUser;
import com.apgift.common.web.ApiPaths;
import com.apgift.quotations.quotation.QuotationDtos.DraftRequest;
import com.apgift.quotations.quotation.QuotationDtos.OwnerQuotations;
import com.apgift.quotations.quotation.QuotationDtos.QuotationView;
import com.apgift.quotations.quotation.QuotationDtos.SendRequest;
import com.apgift.quotations.quotation.QuotationDtos.ValidationView;
import com.apgift.quotations.quotation.QuotationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Owner quotation management (A05). /admin/** is OWNER-only in SecurityConfig. */
@RestController
public class AdminQuotationController {

    private final QuotationService quotations;
    private final CurrentUser currentUser;

    public AdminQuotationController(QuotationService quotations, CurrentUser currentUser) {
        this.quotations = quotations;
        this.currentUser = currentUser;
    }

    @GetMapping(ApiPaths.ADMIN + "/orders/{reference}/quotations")
    public OwnerQuotations list(@PathVariable String reference) {
        return quotations.listForOrder(reference);
    }

    /** Creates the next draft version (version 1 from the request, later versions copied from the latest). */
    @PostMapping(ApiPaths.ADMIN + "/orders/{reference}/quotations")
    public ResponseEntity<QuotationView> create(@PathVariable String reference) {
        return ResponseEntity.status(HttpStatus.CREATED).body(quotations.createVersion(reference, currentUser.id()));
    }

    @GetMapping(ApiPaths.ADMIN + "/quotations/{id}")
    public QuotationView get(@PathVariable long id) {
        return quotations.get(id);
    }

    @PatchMapping(ApiPaths.ADMIN + "/quotations/{id}/draft")
    public QuotationView updateDraft(@PathVariable long id, @Valid @RequestBody DraftRequest request) {
        return quotations.updateDraft(id, request);
    }

    /** Product availability and delivery feasibility of the version (Check Availability). */
    @GetMapping(ApiPaths.ADMIN + "/quotations/{id}/validation")
    public ValidationView validate(@PathVariable long id) {
        return quotations.validate(id);
    }

    @PostMapping(ApiPaths.ADMIN + "/quotations/{id}/send")
    public QuotationView send(@PathVariable long id, @RequestBody(required = false) SendRequest request) {
        return quotations.send(id, request, currentUser.id());
    }
}
