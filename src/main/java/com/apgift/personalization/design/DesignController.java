package com.apgift.personalization.design;

import com.apgift.accounts.security.CurrentUser;
import com.apgift.common.exception.ApiException;
import com.apgift.common.files.FileStorageService.FileContent;
import com.apgift.common.response.PageResponse;
import com.apgift.common.web.ApiPaths;
import com.apgift.personalization.design.DesignDtos.ApprovalRequest;
import com.apgift.personalization.design.DesignDtos.ChangeRequest;
import com.apgift.personalization.design.DesignDtos.DesignSummary;
import com.apgift.personalization.design.DesignDtos.DesignView;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Design approval by design id. Customers see only their own designs; the owner uploads versions. Order-linked
 * routes ({@code /orders/{ref}/designs}) are added when Module 4 exists; see INTEGRATION_CONTRACTS.md.
 */
@RestController
public class DesignController {

    private final DesignApprovalService designs;
    private final CurrentUser currentUser;

    public DesignController(DesignApprovalService designs, CurrentUser currentUser) {
        this.designs = designs;
        this.currentUser = currentUser;
    }

    @GetMapping(ApiPaths.V1 + "/me/designs")
    public List<DesignSummary> myDesigns() {
        return designs.customerList(customer());
    }

    @GetMapping(ApiPaths.V1 + "/me/designs/{id}")
    public DesignView myDesign(@PathVariable UUID id) {
        return designs.customerGet(customer(), id);
    }

    @GetMapping(ApiPaths.V1 + "/me/designs/{id}/versions/{version}/file")
    public ResponseEntity<InputStreamResource> myDesignFile(@PathVariable UUID id, @PathVariable int version) {
        return stream(designs.customerFile(customer(), id, version));
    }

    @PostMapping(ApiPaths.V1 + "/me/designs/{id}/versions/{version}/approve")
    public DesignView approve(@PathVariable UUID id, @PathVariable int version,
            @Valid @RequestBody(required = false) ApprovalRequest body) {
        return designs.approve(customer(), id, version, body == null ? null : body.comment());
    }

    @PostMapping(ApiPaths.V1 + "/me/designs/{id}/versions/{version}/request-changes")
    public DesignView requestChanges(@PathVariable UUID id, @PathVariable int version,
            @Valid @RequestBody ChangeRequest body) {
        return designs.requestChanges(customer(), id, version, body.message());
    }

    @GetMapping(ApiPaths.ADMIN + "/designs")
    public PageResponse<DesignSummary> ownerList(@RequestParam(required = false) DesignStatus status,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return designs.ownerList(status, page, size);
    }

    @GetMapping(ApiPaths.ADMIN + "/designs/{id}")
    public DesignView ownerGet(@PathVariable UUID id) {
        return designs.ownerGet(id);
    }

    @PostMapping(path = ApiPaths.ADMIN + "/designs/{id}/versions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DesignView> upload(@PathVariable UUID id, @RequestParam("file") MultipartFile file,
            @RequestParam(value = "note", required = false) String note) {
        return ResponseEntity.status(HttpStatus.CREATED).body(designs.uploadVersion(currentUser.id(), id, file, note));
    }

    @GetMapping(ApiPaths.ADMIN + "/designs/{id}/versions/{version}/file")
    public ResponseEntity<InputStreamResource> ownerFile(@PathVariable UUID id, @PathVariable int version) {
        return stream(designs.ownerFile(id, version));
    }

    private long customer() {
        if (currentUser.isOwner()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CUSTOMER_ONLY", "Only the customer can review this design.");
        }
        return currentUser.id();
    }

    private static ResponseEntity<InputStreamResource> stream(FileContent content) {
        boolean image = content.file().getContentType().startsWith("image/");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.file().getContentType()))
                .contentLength(content.file().getSizeBytes())
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION, (image ? ContentDisposition.inline()
                        : ContentDisposition.attachment()).filename(content.file().getOriginalName()).build().toString())
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .body(new InputStreamResource(content.stream()));
    }
}
