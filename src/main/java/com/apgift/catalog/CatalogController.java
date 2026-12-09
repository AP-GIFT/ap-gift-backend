package com.apgift.catalog;

import com.apgift.catalog.category.CategoryDtos.PublicCategory;
import com.apgift.catalog.category.CategoryService;
import com.apgift.catalog.product.Occasion;
import com.apgift.catalog.product.PricingMode;
import com.apgift.catalog.product.ProductDtos.ProductCard;
import com.apgift.catalog.product.ProductDtos.ProductDetail;
import com.apgift.catalog.product.ProductSearch;
import com.apgift.catalog.product.ProductSearch.SortOrder;
import com.apgift.catalog.product.ProductService;
import com.apgift.common.response.PageResponse;
import com.apgift.common.web.ApiPaths;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Public catalog for guests and customers. Only active products in active categories are returned. */
@RestController
public class CatalogController {

    private final ProductService products;
    private final CategoryService categories;

    public CatalogController(ProductService products, CategoryService categories) {
        this.products = products;
        this.categories = categories;
    }

    /**
     * Search and filter. sort: featured (default), newest, price_asc, price_desc, name.
     * category accepts a slug; sizes and colors may repeat. size is the page size (max 48).
     */
    @GetMapping(ApiPaths.V1 + "/products")
    public PageResponse<ProductCard> search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            @RequestParam(required = false) List<String> sizes,
            @RequestParam(required = false) List<String> colors,
            @RequestParam(required = false) Occasion occasion,
            @RequestParam(required = false) PricingMode pricingMode,
            @RequestParam(required = false) Boolean personalisable,
            @RequestParam(required = false) Boolean giftBoxEligible,
            @RequestParam(required = false) Boolean featured,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "12") int size) {
        return products.search(new ProductSearch(limit(q), categoryId, category, minPrice, maxPrice, sizes, colors,
                occasion, pricingMode, personalisable, giftBoxEligible, featured, null, true),
                SortOrder.parse(sort, SortOrder.FEATURED), page, size);
    }

    @GetMapping(ApiPaths.V1 + "/products/facets")
    public com.apgift.catalog.product.ProductDtos.CatalogFacets facets(@RequestParam(required = false) String category) {
        return products.facets(category);
    }

    @GetMapping(ApiPaths.V1 + "/products/{idOrSlug}")
    public ProductDetail detail(@PathVariable String idOrSlug) {
        return products.detail(idOrSlug);
    }

    @GetMapping(ApiPaths.V1 + "/categories")
    public ResponseEntity<List<PublicCategory>> categories() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofMinutes(1)).cachePublic())
                .body(categories.publicCategories());
    }

    static String limit(String q) {
        return q == null ? null : q.length() > 100 ? q.substring(0, 100) : q;
    }
}
