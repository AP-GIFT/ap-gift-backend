package com.apgift.accounts.settings;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/** Request and response bodies of the business settings endpoints. */
public final class SettingsDtos {

    private static final String PHONE = "^\\s*((\\+94|0094|94|0)?[\\s\\-]?[1-9]\\d(?:[\\s\\-]?\\d){7})?\\s*$";
    private static final String URL = "^\\s*(https://\\S+)?\\s*$";

    private SettingsDtos() {
    }

    /** Owner update of the business profile. Empty optional fields are stored as "not set". */
    public record BusinessProfileRequest(
            @NotBlank @Size(max = 120) String businessName,
            @Size(max = 500) String description,
            @NotBlank @Size(max = 300) String shopAddress,
            @Pattern(regexp = PHONE, message = "must be a valid Sri Lankan phone number") String contactPhone,
            @Pattern(regexp = PHONE, message = "must be a valid Sri Lankan phone number") String whatsappNumber,
            @Email @Size(max = 254) String email,
            @Size(max = 300) @Pattern(regexp = URL, message = "must be an https:// link") String facebookUrl,
            @Size(max = 300) @Pattern(regexp = URL, message = "must be an https:// link") String instagramUrl,
            @Size(max = 300) String openingHours,
            @NotNull Long version) {
    }

    public record BusinessProfileResponse(String businessName, String description, String shopAddress,
            String contactPhone, String whatsappNumber, String email, String facebookUrl, String instagramUrl,
            String openingHours, String logoUrl, long version, Instant updatedAt, String updatedBy) {
    }

    public record PolicyRequest(
            @NotBlank @Size(max = 60)
            @Pattern(regexp = "^[a-z0-9]+(-[a-z0-9]+)*$", message = "use lower-case letters, digits and hyphens")
            String slug,
            @NotNull StorePolicy.Category category,
            @NotBlank @Size(max = 150) String title,
            @NotBlank @Size(max = 20000) String content,
            @Min(0) @Max(10000) int displayOrder,
            boolean published,
            Long version) {
    }

    public record PolicyResponse(Long id, String slug, StorePolicy.Category category, String title, String content,
            int displayOrder, boolean published, long version, Instant updatedAt) {

        static PolicyResponse from(StorePolicy p) {
            return new PolicyResponse(p.getId(), p.getSlug(), p.getCategory(), p.getTitle(), p.getContent(),
                    p.getDisplayOrder(), p.isPublished(), p.getVersion(), p.getUpdatedAt());
        }
    }

    public record PublicPolicy(String slug, StorePolicy.Category category, String title, String content) {
    }

    /** Public business information for the storefront (Contact and Policies page, footer). */
    public record PublicBusinessInfo(String businessName, String description, String shopAddress,
            String contactPhone, String whatsappNumber, String email, String facebookUrl, String instagramUrl,
            String openingHours, String logoUrl, List<PublicPolicy> faqs, List<PublicPolicy> policies) {
    }
}
