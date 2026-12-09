package com.apgift.accounts.settings;

import com.apgift.accounts.settings.SettingsDtos.BusinessProfileRequest;
import com.apgift.accounts.settings.SettingsDtos.BusinessProfileResponse;
import com.apgift.accounts.settings.SettingsDtos.PolicyRequest;
import com.apgift.accounts.settings.SettingsDtos.PolicyResponse;
import com.apgift.accounts.settings.SettingsDtos.PublicBusinessInfo;
import com.apgift.accounts.settings.SettingsDtos.PublicPolicy;
import com.apgift.accounts.user.ContactNormalizer;
import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.files.FileStorageService;
import com.apgift.common.files.StoredFile;
import com.apgift.common.files.UploadPolicy;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** General business profile, logo and store policies (Module 1). Owner edits; the public reads. */
@Service
public class BusinessSettingsService {

    private final BusinessSettingsRepository settings;
    private final StorePolicyRepository policies;
    private final FileStorageService files;
    private final AuditLogService auditLog;

    public BusinessSettingsService(BusinessSettingsRepository settings, StorePolicyRepository policies,
            FileStorageService files, AuditLogService auditLog) {
        this.settings = settings;
        this.policies = policies;
        this.files = files;
        this.auditLog = auditLog;
    }

    @Transactional(readOnly = true)
    public PublicBusinessInfo publicInfo() {
        BusinessSettings s = load();
        List<StorePolicy> published = policies.findByPublishedTrueOrderByCategoryAscDisplayOrderAscIdAsc();
        return new PublicBusinessInfo(s.getBusinessName(), s.getDescription(), s.getShopAddress(),
                s.getContactPhone(), s.getWhatsappNumber(), s.getEmail(), s.getFacebookUrl(), s.getInstagramUrl(),
                s.getOpeningHours(), logoUrl(s),
                published.stream().filter(p -> p.getCategory() == StorePolicy.Category.FAQ).map(this::toPublic)
                        .toList(),
                published.stream().filter(p -> p.getCategory() == StorePolicy.Category.POLICY).map(this::toPublic)
                        .toList());
    }

    @Transactional(readOnly = true)
    public BusinessProfileResponse profile() {
        return toResponse(load());
    }

    @Transactional
    public BusinessProfileResponse updateProfile(BusinessProfileRequest r) {
        BusinessSettings s = load();
        if (r.version() != s.getVersion()) {
            throw staleData();
        }
        s.update(r.businessName().trim(), trim(r.description()), r.shopAddress().trim(), phone(r.contactPhone()),
                phone(r.whatsappNumber()), trim(r.email()), trim(r.facebookUrl()), trim(r.instagramUrl()),
                trim(r.openingHours()));
        s = settings.saveAndFlush(s);
        auditLog.record("BUSINESS_PROFILE_UPDATED", "business_settings", 1, null);
        return toResponse(s);
    }

    @Transactional
    public BusinessProfileResponse replaceLogo(MultipartFile upload, long ownerId) {
        BusinessSettings s = load();
        StoredFile stored = files.store(upload, UploadPolicy.BUSINESS_LOGO, ownerId);
        Long previous = s.getLogoFileId();
        s.setLogoFileId(stored.getId());
        s = settings.saveAndFlush(s);
        files.findActive(previous).ifPresent(files::delete);
        auditLog.record("BUSINESS_LOGO_REPLACED", "business_settings", 1, Map.of("file", stored.getPublicId()));
        return toResponse(s);
    }

    @Transactional
    public BusinessProfileResponse removeLogo() {
        BusinessSettings s = load();
        Long previous = s.getLogoFileId();
        if (previous != null) {
            s.setLogoFileId(null);
            s = settings.saveAndFlush(s);
            files.findActive(previous).ifPresent(files::delete);
            auditLog.record("BUSINESS_LOGO_REMOVED", "business_settings", 1, null);
        }
        return toResponse(s);
    }

    @Transactional(readOnly = true)
    public List<PolicyResponse> allPolicies() {
        return policies.findAllByOrderByCategoryAscDisplayOrderAscIdAsc().stream().map(PolicyResponse::from).toList();
    }

    @Transactional
    public PolicyResponse createPolicy(PolicyRequest r) {
        if (policies.existsBySlug(r.slug())) {
            throw new ConflictException("POLICY_SLUG_TAKEN", "Another entry already uses this short name.");
        }
        StorePolicy policy = new StorePolicy(r.slug());
        policy.update(r.category(), r.title().trim(), r.content().trim(), r.displayOrder(), r.published());
        policy = policies.saveAndFlush(policy);
        auditLog.record("POLICY_CREATED", "store_policy", policy.getId(), Map.of("slug", policy.getSlug()));
        return PolicyResponse.from(policy);
    }

    @Transactional
    public PolicyResponse updatePolicy(long id, PolicyRequest r) {
        StorePolicy policy = policies.findById(id).orElseThrow(BusinessSettingsService::policyNotFound);
        if (r.version() != null && r.version() != policy.getVersion()) {
            throw staleData();
        }
        if (!policy.getSlug().equals(r.slug())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "POLICY_SLUG_IMMUTABLE",
                    "The short name of an existing entry cannot be changed.");
        }
        policy.update(r.category(), r.title().trim(), r.content().trim(), r.displayOrder(), r.published());
        policy = policies.saveAndFlush(policy);
        auditLog.record("POLICY_UPDATED", "store_policy", id,
                Map.of("slug", policy.getSlug(), "published", policy.isPublished()));
        return PolicyResponse.from(policy);
    }

    @Transactional
    public void deletePolicy(long id) {
        StorePolicy policy = policies.findById(id).orElseThrow(BusinessSettingsService::policyNotFound);
        policies.delete(policy);
        auditLog.record("POLICY_DELETED", "store_policy", id, Map.of("slug", policy.getSlug()));
    }

    private BusinessSettings load() {
        return settings.findById(BusinessSettings.SINGLETON_ID)
                .orElseThrow(() -> new IllegalStateException("business_settings row is missing"));
    }

    private String logoUrl(BusinessSettings s) {
        return files.findActive(s.getLogoFileId()).map(f -> FileStorageService.urlOf(f.getPublicId())).orElse(null);
    }

    private BusinessProfileResponse toResponse(BusinessSettings s) {
        return new BusinessProfileResponse(s.getBusinessName(), s.getDescription(), s.getShopAddress(),
                s.getContactPhone(), s.getWhatsappNumber(), s.getEmail(), s.getFacebookUrl(), s.getInstagramUrl(),
                s.getOpeningHours(), logoUrl(s), s.getVersion(), s.getUpdatedAt(), s.getUpdatedBy());
    }

    private PublicPolicy toPublic(StorePolicy p) {
        return new PublicPolicy(p.getSlug(), p.getCategory(), p.getTitle(), p.getContent());
    }

    private static String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String phone(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String phone = ContactNormalizer.phone(value);
        if (phone == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PHONE", "Enter a valid Sri Lankan phone number.");
        }
        return phone;
    }

    private static ApiException staleData() {
        return new ConflictException("STALE_DATA", "This record was changed by someone else. Reload and try again.");
    }

    private static ApiException policyNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "POLICY_NOT_FOUND", "Policy not found.");
    }
}
