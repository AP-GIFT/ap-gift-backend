package com.apgift.catalog.product;

import com.apgift.catalog.integration.StockAvailability;
import com.apgift.catalog.product.ProductDtos.ProductCard;
import com.apgift.catalog.product.ProductDtos.ProductDetail;
import com.apgift.catalog.product.ProductSearch.SortOrder;
import com.apgift.common.exception.ApiException;
import com.apgift.common.response.PageResponse;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Public catalog: only ACTIVE products in active categories, without stock quantities or internal data. */
@Service
public class ProductService {

    public static final int MAX_PUBLIC_PAGE_SIZE = 48;

    private final ProductRepository products;
    private final ProductVariantRepository variants;
    private final ProductMapper mapper;
    private final AvailabilityResolver availability;

    public ProductService(ProductRepository products, ProductVariantRepository variants, ProductMapper mapper,
            AvailabilityResolver availability) {
        this.products = products;
        this.variants = variants;
        this.mapper = mapper;
        this.availability = availability;
    }

    @Transactional(readOnly = true)
    public PageResponse<ProductCard> search(ProductSearch search, SortOrder sort, int page, int size) {
        Page<Product> result = products.findAll(search.toSpecification(),
                PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PUBLIC_PAGE_SIZE), sort.toSort()));
        Map<Long, StockAvailability> stock = availability.lookup(result.getContent());
        return PageResponse.from(result, p -> mapper.card(p, stock));
    }

    /** Sizes, colours and the price range of public products, for the catalog filters. */
    @Transactional(readOnly = true)
    public ProductDtos.CatalogFacets facets(String categorySlug) {
        String slug = categorySlug == null || categorySlug.isBlank() ? null
                : categorySlug.trim().toLowerCase(java.util.Locale.ROOT);
        List<Object[]> range = variants.publicPriceRange(slug);
        Object[] r = range.isEmpty() ? new Object[2] : range.getFirst();
        return new ProductDtos.CatalogFacets(variants.publicSizes(slug), variants.publicColors(slug),
                (java.math.BigDecimal) r[0], (java.math.BigDecimal) r[1]);
    }

    /** By numeric id or slug. Hidden products answer 404 so their existence is not revealed. */
    @Transactional(readOnly = true)
    public ProductDetail detail(String idOrSlug) {
        Product product = find(idOrSlug).filter(Product::isPublic).orElseThrow(ProductService::notFound);
        return mapper.detail(product, availability.lookup(List.of(product)));
    }

    private java.util.Optional<Product> find(String idOrSlug) {
        if (idOrSlug.matches("\\d{1,18}")) {
            return products.findById(Long.parseLong(idOrSlug));
        }
        return products.findBySlug(idOrSlug.toLowerCase(java.util.Locale.ROOT));
    }

    static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND", "Product not found.");
    }
}
