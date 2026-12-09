package com.apgift.catalog.category;

import com.apgift.catalog.CatalogUploads;
import com.apgift.catalog.Slugs;
import com.apgift.catalog.category.CategoryDtos.AdminCategory;
import com.apgift.catalog.category.CategoryDtos.CategoryRequest;
import com.apgift.catalog.category.CategoryDtos.PublicCategory;
import com.apgift.catalog.product.ProductRepository;
import com.apgift.catalog.product.ProductStatus;
import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.files.FileStorageService;
import com.apgift.common.files.StoredFile;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** Category browsing (public) and administration (owner). Categories are deactivated, never deleted. */
@Service
public class CategoryService {

    private final CategoryRepository categories;
    private final ProductRepository products;
    private final FileStorageService files;
    private final AuditLogService auditLog;

    public CategoryService(CategoryRepository categories, ProductRepository products, FileStorageService files,
            AuditLogService auditLog) {
        this.categories = categories;
        this.products = products;
        this.files = files;
        this.auditLog = auditLog;
    }

    @Transactional(readOnly = true)
    public List<PublicCategory> publicCategories() {
        Map<Long, Long> counts = activeCounts();
        return categories.findByActiveTrueOrderByDisplayOrderAscNameAsc().stream()
                .map(c -> new PublicCategory(c.getId(), c.getSlug(), c.getName(), c.getDescription(), imageUrl(c),
                        counts.getOrDefault(c.getId(), 0L)))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AdminCategory> adminCategories() {
        Map<Long, Long> counts = activeCounts();
        return categories.findAllByOrderByDisplayOrderAscNameAsc().stream()
                .map(c -> toAdmin(c, counts.getOrDefault(c.getId(), 0L)))
                .toList();
    }

    @Transactional
    public AdminCategory create(CategoryRequest r) {
        String name = r.name().trim();
        if (categories.existsByNameIgnoreCase(name)) {
            throw nameTaken();
        }
        Category c = new Category(name, Slugs.unique(name, 90, categories::existsBySlug));
        c.update(name, trim(r.description()), r.displayOrder(), r.active() == null || r.active());
        c = categories.saveAndFlush(c);
        auditLog.record("CATEGORY_CREATED", "category", c.getId(), Map.of("name", name));
        return toAdmin(c, 0);
    }

    @Transactional
    public AdminCategory update(long id, CategoryRequest r) {
        Category c = load(id);
        if (r.version() == null || r.version() != c.getVersion()) {
            throw staleData();
        }
        String name = r.name().trim();
        if (categories.existsByNameIgnoreCaseAndIdNot(name, id)) {
            throw nameTaken();
        }
        boolean active = r.active() == null ? c.isActive() : r.active();
        c.update(name, trim(r.description()), r.displayOrder(), active);
        c = categories.saveAndFlush(c);
        auditLog.record("CATEGORY_UPDATED", "category", id, Map.of("name", name, "active", active));
        return toAdmin(c, activeCounts().getOrDefault(id, 0L));
    }

    @Transactional
    public AdminCategory replaceImage(long id, MultipartFile upload, long ownerId) {
        Category c = load(id);
        StoredFile stored = files.store(upload, CatalogUploads.CATEGORY_IMAGE, ownerId);
        Long previous = c.getImageFileId();
        c.setImage(stored.getId(), stored.getPublicId());
        c = categories.saveAndFlush(c);
        files.findActive(previous).ifPresent(files::delete);
        auditLog.record("CATEGORY_IMAGE_REPLACED", "category", id, Map.of("file", stored.getPublicId()));
        return toAdmin(c, activeCounts().getOrDefault(id, 0L));
    }

    @Transactional
    public AdminCategory removeImage(long id) {
        Category c = load(id);
        Long previous = c.getImageFileId();
        if (previous != null) {
            c.setImage(null, null);
            c = categories.saveAndFlush(c);
            files.findActive(previous).ifPresent(files::delete);
            auditLog.record("CATEGORY_IMAGE_REMOVED", "category", id, null);
        }
        return toAdmin(c, activeCounts().getOrDefault(id, 0L));
    }

    public Category load(long id) {
        return categories.findById(id).orElseThrow(
                () -> new ApiException(HttpStatus.NOT_FOUND, "CATEGORY_NOT_FOUND", "Category not found."));
    }

    private AdminCategory toAdmin(Category c, long activeCount) {
        return new AdminCategory(c.getId(), c.getSlug(), c.getName(), c.getDescription(), c.getDisplayOrder(),
                c.isActive(), imageUrl(c), activeCount,
                c.getId() == null ? 0 : products.countByCategoryIdAndStatusNot(c.getId(), ProductStatus.ARCHIVED),
                c.getVersion(), c.getUpdatedAt());
    }

    private Map<Long, Long> activeCounts() {
        Map<Long, Long> counts = new HashMap<>();
        for (Object[] row : products.countActiveByCategory()) {
            counts.put((Long) row[0], (Long) row[1]);
        }
        return counts;
    }

    private static String imageUrl(Category c) {
        return c.getImagePublicId() == null ? null : FileStorageService.urlOf(c.getImagePublicId());
    }

    private static String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static ApiException nameTaken() {
        return new ConflictException("CATEGORY_NAME_TAKEN", "Another category already uses this name.");
    }

    private static ApiException staleData() {
        return new ConflictException("STALE_DATA", "This record was changed by someone else. Reload and try again.");
    }
}
