package com.apgift.catalog;

import com.apgift.accounts.security.CurrentUser;
import com.apgift.catalog.category.CategoryDtos.AdminCategory;
import com.apgift.catalog.category.CategoryDtos.CategoryRequest;
import com.apgift.catalog.category.CategoryService;
import com.apgift.catalog.dashboard.DashboardData.CatalogSummary;
import com.apgift.catalog.dashboard.DashboardData.DashboardResponse;
import com.apgift.catalog.dashboard.DashboardService;
import com.apgift.catalog.product.PricingMode;
import com.apgift.catalog.product.ProductAdminService;
import com.apgift.catalog.product.ProductDtos.AdminProduct;
import com.apgift.catalog.product.ProductDtos.AdminProductRow;
import com.apgift.catalog.product.ProductDtos.ImageOrderRequest;
import com.apgift.catalog.product.ProductDtos.ProductRequest;
import com.apgift.catalog.product.ProductDtos.StatusRequest;
import com.apgift.catalog.product.ProductSearch;
import com.apgift.catalog.product.ProductSearch.SortOrder;
import com.apgift.catalog.product.ProductStatus;
import com.apgift.common.response.PageResponse;
import com.apgift.common.web.ApiPaths;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Owner-only catalog administration and dashboard (all under /api/v1/admin, OWNER role required). */
@RestController
public class AdminCatalogController {

    private static final String PRODUCTS = ApiPaths.ADMIN + "/products";
    private static final String CATEGORIES = ApiPaths.ADMIN + "/categories";

    private final ProductAdminService products;
    private final CategoryService categories;
    private final DashboardService dashboard;
    private final CurrentUser currentUser;

    public AdminCatalogController(ProductAdminService products, CategoryService categories,
            DashboardService dashboard, CurrentUser currentUser) {
        this.products = products;
        this.categories = categories;
        this.dashboard = dashboard;
        this.currentUser = currentUser;
    }

    // ---------- products ----------

    /** status may repeat; default is every status except ARCHIVED. sort: updated (default), name, newest, price_asc, price_desc. */
    @GetMapping(PRODUCTS)
    public PageResponse<AdminProductRow> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) List<ProductStatus> status,
            @RequestParam(required = false) PricingMode pricingMode,
            @RequestParam(required = false) Boolean personalisable,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Set<ProductStatus> statuses = status == null || status.isEmpty()
                ? EnumSet.of(ProductStatus.ACTIVE, ProductStatus.INACTIVE) : EnumSet.copyOf(status);
        return products.list(new ProductSearch(CatalogController.limit(q), categoryId, null, null, null, null, null,
                null, pricingMode, personalisable, null, null, statuses, false),
                SortOrder.parse(sort, SortOrder.UPDATED), page, size);
    }

    @GetMapping(PRODUCTS + "/summary")
    public CatalogSummary summary() {
        return dashboard.catalogSummary();
    }

    @GetMapping(PRODUCTS + "/{id}")
    public AdminProduct get(@PathVariable long id) {
        return products.get(id);
    }

    @PostMapping(PRODUCTS)
    public ResponseEntity<AdminProduct> create(@Valid @RequestBody ProductRequest request) {
        AdminProduct created = products.create(request);
        return ResponseEntity.created(URI.create(PRODUCTS + "/" + created.id())).body(created);
    }

    /** Full update: the body replaces details, options and personalisation fields. Requires version. */
    @PatchMapping(PRODUCTS + "/{id}")
    public AdminProduct update(@PathVariable long id, @Valid @RequestBody ProductRequest request) {
        return products.update(id, request);
    }

    @PatchMapping(PRODUCTS + "/{id}/status")
    public AdminProduct changeStatus(@PathVariable long id, @Valid @RequestBody StatusRequest request) {
        return products.changeStatus(id, request.status());
    }

    @PostMapping(value = PRODUCTS + "/{id}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AdminProduct addImage(@PathVariable long id, @RequestPart("file") MultipartFile file,
            @RequestParam(required = false) String altText, @RequestParam(required = false) Long variantId) {
        return products.addImage(id, file, altText, variantId, currentUser.id());
    }

    @DeleteMapping(PRODUCTS + "/{id}/images/{imageId}")
    public AdminProduct removeImage(@PathVariable long id, @PathVariable long imageId) {
        return products.removeImage(id, imageId);
    }

    @PutMapping(PRODUCTS + "/{id}/images/order")
    public AdminProduct reorderImages(@PathVariable long id, @Valid @RequestBody ImageOrderRequest request) {
        return products.reorderImages(id, request.imageIds());
    }

    // ---------- categories ----------

    @GetMapping(CATEGORIES)
    public List<AdminCategory> categories() {
        return categories.adminCategories();
    }

    @PostMapping(CATEGORIES)
    public ResponseEntity<AdminCategory> createCategory(@Valid @RequestBody CategoryRequest request) {
        AdminCategory created = categories.create(request);
        return ResponseEntity.created(URI.create(CATEGORIES + "/" + created.id())).body(created);
    }

    @PatchMapping(CATEGORIES + "/{id}")
    public AdminCategory updateCategory(@PathVariable long id, @Valid @RequestBody CategoryRequest request) {
        return categories.update(id, request);
    }

    @PostMapping(value = CATEGORIES + "/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AdminCategory uploadCategoryImage(@PathVariable long id, @RequestPart("file") MultipartFile file) {
        return categories.replaceImage(id, file, currentUser.id());
    }

    @DeleteMapping(CATEGORIES + "/{id}/image")
    public AdminCategory removeCategoryImage(@PathVariable long id) {
        return categories.removeImage(id);
    }

    // ---------- dashboard ----------

    /** Defaults to the last 7 days (Asia/Colombo). Sections from unbuilt modules are UNAVAILABLE. */
    @GetMapping(ApiPaths.ADMIN + "/dashboard")
    public DashboardResponse dashboard(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return dashboard.dashboard(from, to);
    }
}
