package com.apgift.catalog.product;

import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Subquery;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

/**
 * Catalog search filters, shared by the public catalog and the owner product table.
 *
 * @param statuses product statuses to include; the public catalog always uses ACTIVE only
 */
public record ProductSearch(String query, Long categoryId, String categorySlug, BigDecimal minPrice,
        BigDecimal maxPrice, List<String> sizes, List<String> colors, Occasion occasion, PricingMode pricingMode,
        Boolean personalisable, Boolean giftBoxEligible, Boolean featured, Set<ProductStatus> statuses,
        boolean publicOnly) {

    public enum SortOrder {
        FEATURED, NEWEST, PRICE_ASC, PRICE_DESC, NAME, UPDATED;

        public static SortOrder parse(String value, SortOrder fallback) {
            if (value == null || value.isBlank()) {
                return fallback;
            }
            try {
                return valueOf(value.trim().toUpperCase(Locale.ROOT).replace('-', '_'));
            } catch (IllegalArgumentException ex) {
                return fallback;
            }
        }

        public Sort toSort() {
            return switch (this) {
                case FEATURED -> Sort.by(Sort.Order.desc("featured"), Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
                case NEWEST -> Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
                case PRICE_ASC -> Sort.by(Sort.Order.asc("priceFrom").nullsLast(), Sort.Order.asc("id"));
                case PRICE_DESC -> Sort.by(Sort.Order.desc("priceFrom").nullsLast(), Sort.Order.asc("id"));
                case NAME -> Sort.by(Sort.Order.asc("name"), Sort.Order.asc("id"));
                case UPDATED -> Sort.by(Sort.Order.desc("updatedAt"), Sort.Order.desc("id"));
            };
        }
    }

    static String likePattern(String text) {
        String escaped = text.trim().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    public Specification<Product> toSpecification() {
        return (root, cq, cb) -> {
            List<Predicate> and = new ArrayList<>();
            var category = root.join("category");
            if (publicOnly) {
                and.add(cb.equal(root.get("status"), ProductStatus.ACTIVE));
                and.add(cb.isTrue(category.get("active")));
            } else if (statuses != null && !statuses.isEmpty()) {
                and.add(root.get("status").in(statuses));
            }
            if (query != null && !query.isBlank()) {
                String like = likePattern(query);
                and.add(cb.or(cb.like(cb.lower(root.get("name")), like, '\\'),
                        cb.like(cb.lower(cb.coalesce(root.get("shortDescription"), "")), like, '\\'),
                        cb.like(cb.lower(category.get("name")), like, '\\')));
            }
            if (categoryId != null) {
                and.add(cb.equal(category.get("id"), categoryId));
            }
            if (categorySlug != null && !categorySlug.isBlank()) {
                and.add(cb.equal(category.get("slug"), categorySlug.trim().toLowerCase(Locale.ROOT)));
            }
            if (minPrice != null) {
                and.add(cb.greaterThanOrEqualTo(root.get("priceTo"), minPrice));
            }
            if (maxPrice != null) {
                and.add(cb.lessThanOrEqualTo(root.get("priceFrom"), maxPrice));
            }
            if (pricingMode != null) {
                and.add(cb.equal(root.get("pricingMode"), pricingMode));
            }
            if (giftBoxEligible != null) {
                and.add(cb.equal(root.get("giftBoxEligible"), giftBoxEligible));
            }
            if (featured != null) {
                and.add(cb.equal(root.get("featured"), featured));
            }
            if (occasion != null) {
                and.add(cb.isMember(occasion, root.<Set<Occasion>>get("occasions")));
            }
            if (personalisable != null) {
                Subquery<Long> fields = cq.subquery(Long.class);
                var f = fields.from(CustomizationFieldDef.class);
                fields.select(f.get("id")).where(cb.equal(f.get("product"), root));
                and.add(personalisable ? cb.exists(fields) : cb.not(cb.exists(fields)));
            }
            addVariantOption(and, root, cq, cb, "sizeLabel", sizes);
            addVariantOption(and, root, cq, cb, "colorLabel", colors);
            return cb.and(and.toArray(Predicate[]::new));
        };
    }

    private static void addVariantOption(List<Predicate> and, jakarta.persistence.criteria.Root<Product> root,
            jakarta.persistence.criteria.CriteriaQuery<?> cq, jakarta.persistence.criteria.CriteriaBuilder cb,
            String attribute, List<String> values) {
        if (values == null || values.isEmpty()) {
            return;
        }
        List<String> lower = values.stream().filter(v -> v != null && !v.isBlank())
                .map(v -> v.trim().toLowerCase(Locale.ROOT)).toList();
        if (lower.isEmpty()) {
            return;
        }
        Subquery<Long> sub = cq.subquery(Long.class);
        var v = sub.from(ProductVariant.class);
        sub.select(v.get("id")).where(cb.equal(v.get("product"), root), cb.isTrue(v.get("active")),
                cb.lower(v.get(attribute)).in(lower));
        and.add(cb.exists(sub));
    }
}
