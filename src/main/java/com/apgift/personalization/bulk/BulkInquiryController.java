package com.apgift.personalization.bulk;

import com.apgift.common.response.PageResponse;
import com.apgift.common.web.ApiPaths;
import com.apgift.personalization.bulk.BulkInquiryDtos.BulkInquiryRequest;
import com.apgift.personalization.bulk.BulkInquiryDtos.BulkInquiryRules;
import com.apgift.personalization.bulk.BulkInquiryDtos.BulkInquiryView;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Bulk purchase inquiries: drafts for guests and customers, submission for customers, read-only owner list. */
@RestController
public class BulkInquiryController {

    private final BulkInquiryService service;

    public BulkInquiryController(BulkInquiryService service) {
        this.service = service;
    }

    @GetMapping(ApiPaths.V1 + "/bulk-inquiries/rules")
    public BulkInquiryRules rules() {
        return service.rules();
    }

    @GetMapping(ApiPaths.V1 + "/bulk-inquiries")
    public List<BulkInquiryView> list(HttpServletRequest request, HttpServletResponse response) {
        return service.list(request, response);
    }

    @PostMapping(ApiPaths.V1 + "/bulk-inquiries")
    public ResponseEntity<BulkInquiryView> create(HttpServletRequest request, HttpServletResponse response,
            @Valid @RequestBody BulkInquiryRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request, response, body));
    }

    @GetMapping(ApiPaths.V1 + "/bulk-inquiries/{id}")
    public BulkInquiryView get(HttpServletRequest request, HttpServletResponse response, @PathVariable UUID id) {
        return service.get(request, response, id);
    }

    @PutMapping(ApiPaths.V1 + "/bulk-inquiries/{id}")
    public BulkInquiryView update(HttpServletRequest request, HttpServletResponse response, @PathVariable UUID id,
            @Valid @RequestBody BulkInquiryRequest body) {
        return service.update(request, response, id, body);
    }

    @DeleteMapping(ApiPaths.V1 + "/bulk-inquiries/{id}")
    public ResponseEntity<Void> delete(HttpServletRequest request, HttpServletResponse response,
            @PathVariable UUID id) {
        service.delete(request, response, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping(ApiPaths.V1 + "/bulk-inquiries/{id}/submit")
    public BulkInquiryView submit(HttpServletRequest request, HttpServletResponse response, @PathVariable UUID id) {
        return service.submit(request, response, id);
    }

    @GetMapping(ApiPaths.ADMIN + "/bulk-inquiries")
    public PageResponse<BulkInquiryView> ownerList(@RequestParam(required = false) BulkInquiry.Status status,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.ownerList(status, page, size);
    }

    @GetMapping(ApiPaths.ADMIN + "/bulk-inquiries/{id}")
    public BulkInquiryView ownerGet(@PathVariable UUID id) {
        return service.ownerGet(id);
    }
}
