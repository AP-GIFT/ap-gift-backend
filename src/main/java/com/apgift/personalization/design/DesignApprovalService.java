package com.apgift.personalization.design;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.files.FileStorageService;
import com.apgift.common.files.FileStorageService.FileContent;
import com.apgift.common.files.FileVisibility;
import com.apgift.common.files.StoredFile;
import com.apgift.common.files.UploadPolicy;
import com.apgift.common.response.PageResponse;
import com.apgift.common.web.ApiPaths;
import com.apgift.personalization.design.DesignDtos.DesignSummary;
import com.apgift.personalization.design.DesignDtos.DesignView;
import com.apgift.personalization.design.DesignDtos.FeedbackView;
import com.apgift.personalization.design.DesignDtos.VersionView;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Versioned design approval (C05.7, A09). Public Java API for Members 4 and 5:
 * {@link #open}, {@link #findBySubject}, {@link #isApproved}, {@link #cancel}. Rules:
 * <ul>
 *   <li>Only the owner uploads versions; each upload becomes the new current version and supersedes older ones.</li>
 *   <li>Only the customer recorded on the request (the order's customer) can approve or request changes, and only
 *       for the current version while it awaits their decision.</li>
 *   <li>Approved designs are final; versions and feedback are never edited or deleted.</li>
 * </ul>
 */
@Service
public class DesignApprovalService {

    public static final String SUBJECT_ORDER_ITEM = "ORDER_ITEM";

    /** Design proofs: PNG, JPEG, WebP or PDF up to 5 MB, private. */
    public static final UploadPolicy DESIGN_PROOF = new UploadPolicy("DESIGN_PROOF",
            Set.of(UploadPolicy.PNG, UploadPolicy.JPEG, UploadPolicy.WEBP, UploadPolicy.PDF), 5L * 1024 * 1024,
            FileVisibility.PRIVATE);

    private final DesignRequestRepository requests;
    private final FileStorageService fileStorage;
    private final AuditLogService auditLog;
    private final Clock clock;

    public DesignApprovalService(DesignRequestRepository requests, FileStorageService fileStorage,
            AuditLogService auditLog, Clock clock) {
        this.requests = requests;
        this.fileStorage = fileStorage;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ Java API (Members 4 and 5)

    /**
     * Opens (or returns the existing) design request for a personalized order item. Call when the order or custom
     * request containing a design-approval product is created. Idempotent per subject.
     *
     * @param subjectReference stable item reference from Module 4, for example "AP-2026-00142/1"
     * @param customerUserId   the order's customer: the only person who may approve
     * @throws ApiException 409 DESIGN_SUBJECT_CONFLICT when the subject already belongs to another customer
     */
    @Transactional
    public DesignSummary open(String subjectType, String subjectReference, long customerUserId, String productName,
            String customerInstructions) {
        if (!SUBJECT_ORDER_ITEM.equals(subjectType) || subjectReference == null || subjectReference.isBlank()
                || subjectReference.length() > 80 || productName == null || productName.isBlank()) {
            throw new IllegalArgumentException("Invalid design subject");
        }
        Optional<DesignRequest> existing = requests.findBySubjectTypeAndSubjectReference(subjectType,
                subjectReference);
        if (existing.isPresent()) {
            if (!existing.get().getCustomerUserId().equals(customerUserId)) {
                throw new ApiException(HttpStatus.CONFLICT, "DESIGN_SUBJECT_CONFLICT",
                        "A design request already exists for this item.");
            }
            return summary(existing.get());
        }
        String instructions = customerInstructions == null ? null
                : customerInstructions.substring(0, Math.min(2000, customerInstructions.length()));
        DesignRequest created = requests.save(new DesignRequest(subjectType, subjectReference, customerUserId,
                productName.length() > 160 ? productName.substring(0, 160) : productName, instructions,
                Instant.now(clock)));
        return summary(created);
    }

    @Transactional(readOnly = true)
    public Optional<DesignSummary> findBySubject(String subjectType, String subjectReference) {
        return requests.findBySubjectTypeAndSubjectReference(subjectType, subjectReference).map(this::summary);
    }

    /** findBySubject for many subjects in one query, keyed by subject reference (subjects without one are left out). */
    @Transactional(readOnly = true)
    public Map<String, DesignSummary> findBySubjects(String subjectType, java.util.Collection<String> subjectReferences) {
        Map<String, DesignSummary> result = new java.util.HashMap<>();
        if (subjectReferences == null || subjectReferences.isEmpty()) {
            return result;
        }
        requests.findBySubjectTypeAndSubjectReferenceIn(subjectType, subjectReferences)
                .forEach(r -> result.put(r.getSubjectReference(), summary(r)));
        return result;
    }

    /** True when the customer approved the current design (Module 5 must check this before printing). */
    @Transactional(readOnly = true)
    public boolean isApproved(String subjectType, String subjectReference) {
        return requests.findBySubjectTypeAndSubjectReference(subjectType, subjectReference)
                .map(r -> r.getStatus() == DesignStatus.APPROVED).orElse(false);
    }

    /** Closes the request when the order or item is cancelled. History is kept. */
    @Transactional
    public void cancel(String subjectType, String subjectReference) {
        requests.findBySubjectTypeAndSubjectReference(subjectType, subjectReference)
                .ifPresent(r -> r.cancel(Instant.now(clock)));
    }

    // ------------------------------------------------------------------ customer

    @Transactional(readOnly = true)
    public List<DesignSummary> customerList(long customerId) {
        return requests.findByCustomerUserIdOrderByUpdatedAtDesc(customerId).stream().map(this::summary).toList();
    }

    @Transactional(readOnly = true)
    public DesignView customerGet(long customerId, UUID id) {
        return view(customerRequest(customerId, id), false, customerId);
    }

    @Transactional(readOnly = true)
    public FileContent customerFile(long customerId, UUID id, int versionNumber) {
        return file(customerRequest(customerId, id), versionNumber);
    }

    @Transactional
    public DesignView approve(long customerId, UUID id, int versionNumber, String comment) {
        DesignRequest request = lockForCustomer(customerId, id);
        DesignVersion current = decidableVersion(request, versionNumber);
        Instant now = Instant.now(clock);
        request.approve(current, customerId, now);
        current.addFeedback(new DesignFeedback(current, customerId, "CUSTOMER", DesignFeedback.Kind.APPROVAL,
                blankToNull(comment), now));
        auditLog.record("DESIGN_APPROVED", "design_request", request.getPublicId(),
                Map.of("version", versionNumber, "subject", request.getSubjectReference()));
        return view(request, false, customerId);
    }

    @Transactional
    public DesignView requestChanges(long customerId, UUID id, int versionNumber, String message) {
        DesignRequest request = lockForCustomer(customerId, id);
        DesignVersion current = decidableVersion(request, versionNumber);
        Instant now = Instant.now(clock);
        request.requestChanges(current, customerId, now);
        current.addFeedback(new DesignFeedback(current, customerId, "CUSTOMER", DesignFeedback.Kind.CHANGE_REQUEST,
                message.trim(), now));
        auditLog.record("DESIGN_CHANGES_REQUESTED", "design_request", request.getPublicId(),
                Map.of("version", versionNumber));
        return view(request, false, customerId);
    }

    // ------------------------------------------------------------------ owner

    @Transactional(readOnly = true)
    public PageResponse<DesignSummary> ownerList(DesignStatus status, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Direction.DESC, "updatedAt"));
        var result = status == null ? requests.findAll(pageable) : requests.findByStatus(status, pageable);
        return PageResponse.from(result.map(this::summary));
    }

    @Transactional(readOnly = true)
    public DesignView ownerGet(UUID id) {
        return view(requests.findByPublicId(id).orElseThrow(DesignApprovalService::notFound), true, null);
    }

    @Transactional(readOnly = true)
    public FileContent ownerFile(UUID id, int versionNumber) {
        return file(requests.findByPublicId(id).orElseThrow(DesignApprovalService::notFound), versionNumber);
    }

    /** Uploads a new design version with an optional note for the customer. */
    @Transactional
    public DesignView uploadVersion(long ownerId, UUID id, MultipartFile upload, String note) {
        DesignRequest request = requests.lockByPublicId(id).orElseThrow(DesignApprovalService::notFound);
        if (request.getStatus() == DesignStatus.APPROVED) {
            throw new ApiException(HttpStatus.CONFLICT, "DESIGN_ALREADY_APPROVED",
                    "This design is already approved. Approved designs cannot be replaced.");
        }
        if (request.getStatus() == DesignStatus.CANCELLED) {
            throw new ApiException(HttpStatus.CONFLICT, "DESIGN_CANCELLED", "This design request was cancelled.");
        }
        String trimmedNote = blankToNull(note);
        if (trimmedNote != null && trimmedNote.length() > 1000) {
            throw new BusinessRuleException("NOTE_TOO_LONG", "The note can be at most 1000 characters.");
        }
        StoredFile stored = fileStorage.store(upload, DESIGN_PROOF, ownerId);
        Instant now = Instant.now(clock);
        DesignVersion created = request.addVersion(stored.getId(), trimmedNote, ownerId, now);
        if (trimmedNote != null) {
            created.addFeedback(new DesignFeedback(created, ownerId, "OWNER", DesignFeedback.Kind.OWNER_NOTE,
                    trimmedNote, now));
        }
        requests.flush();
        auditLog.record("DESIGN_VERSION_UPLOADED", "design_request", request.getPublicId(),
                Map.of("version", created.getVersionNumber()));
        return view(request, true, null);
    }

    /** Pending customer decisions, for the owner dashboard. */
    @Transactional(readOnly = true)
    public long pendingCustomerDecisions() {
        return requests.countByStatus(DesignStatus.AWAITING_CUSTOMER);
    }

    // ------------------------------------------------------------------ helpers

    private DesignRequest customerRequest(long customerId, UUID id) {
        return requests.findByPublicId(id).filter(r -> r.getCustomerUserId().equals(customerId))
                .orElseThrow(DesignApprovalService::notFound);
    }

    private DesignRequest lockForCustomer(long customerId, UUID id) {
        return requests.lockByPublicId(id).filter(r -> r.getCustomerUserId().equals(customerId))
                .orElseThrow(DesignApprovalService::notFound);
    }

    private static DesignVersion decidableVersion(DesignRequest request, int versionNumber) {
        if (versionNumber != request.getCurrentVersion()) {
            throw new ApiException(HttpStatus.CONFLICT, "DESIGN_VERSION_NOT_CURRENT",
                    "This is not the current design version. Please review the latest version.");
        }
        if (request.getStatus() != DesignStatus.AWAITING_CUSTOMER) {
            throw new ApiException(HttpStatus.CONFLICT, "DESIGN_NOT_AWAITING_DECISION",
                    "This design is not waiting for your decision.");
        }
        return request.current();
    }

    private FileContent file(DesignRequest request, int versionNumber) {
        DesignVersion version = request.getVersions().stream().filter(v -> v.getVersionNumber() == versionNumber)
                .findFirst().orElseThrow(DesignApprovalService::notFound);
        return fileStorage.openAuthorized(version.getFileId(), DESIGN_PROOF.purpose());
    }

    private DesignSummary summary(DesignRequest r) {
        return new DesignSummary(r.getPublicId(), r.getSubjectType(), r.getSubjectReference(), r.getProductName(),
                r.getStatus().name(), r.getCurrentVersion(), r.getApprovedVersion(), r.getUpdatedAt());
    }

    private DesignView view(DesignRequest r, boolean ownerView, Long customerId) {
        String base = (ownerView ? ApiPaths.ADMIN : ApiPaths.V1 + "/me") + "/designs/" + r.getPublicId() + "/versions/";
        List<VersionView> versions = r.getVersions().stream().map(v -> {
            StoredFile file = fileStorage.findActive(v.getFileId()).orElse(null);
            return new VersionView(v.getVersionNumber(), v.getStatus().name(), v.getOwnerNote(),
                    base + v.getVersionNumber() + "/file", file == null ? null : file.getOriginalName(),
                    file == null ? null : file.getContentType(), v.getCreatedAt(), v.getDecidedAt(),
                    v.getFeedback().stream().map(f -> new FeedbackView(f.getKind().name(), f.getAuthorRole(),
                            f.getMessage(), f.getCreatedAt())).toList());
        }).toList();
        boolean canDecide = !ownerView && customerId != null && customerId.equals(r.getCustomerUserId())
                && r.getStatus() == DesignStatus.AWAITING_CUSTOMER;
        boolean canUpload = ownerView && r.getStatus() != DesignStatus.APPROVED
                && r.getStatus() != DesignStatus.CANCELLED;
        return new DesignView(r.getPublicId(), r.getSubjectType(), r.getSubjectReference(), r.getProductName(),
                r.getCustomerInstructions(), r.getStatus().name(), r.getCurrentVersion(), r.getApprovedVersion(),
                r.getApprovedAt(), canDecide, canUpload, versions, r.getCreatedAt(), r.getUpdatedAt());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "DESIGN_NOT_FOUND", "This design was not found.");
    }
}
