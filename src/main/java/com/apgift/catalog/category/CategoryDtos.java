package com.apgift.catalog.category;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/** Request and response bodies for categories. */
public final class CategoryDtos {

    private CategoryDtos() {
    }

    /** Public category with the number of products a guest can see. */
    public record PublicCategory(Long id, String slug, String name, String description, String imageUrl,
            long productCount) {
    }

    public record AdminCategory(Long id, String slug, String name, String description, int displayOrder,
            boolean active, String imageUrl, long activeProductCount, long productCount, long version,
            Instant updatedAt) {
    }

    /** Create or update. version is required for updates (optimistic locking). */
    public record CategoryRequest(
            @NotBlank @Size(min = 2, max = 80) String name,
            @Size(max = 300) String description,
            @Min(0) @Max(1000) int displayOrder,
            Boolean active,
            Long version) {
    }
}
