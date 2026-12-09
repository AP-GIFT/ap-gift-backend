package com.apgift.catalog.product;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductVariantRepository extends JpaRepository<ProductVariant, Long> {

    boolean existsBySku(String sku);

    @EntityGraph(attributePaths = {"product", "product.category"})
    List<ProductVariant> findByIdIn(Collection<Long> ids);

    /** Variants whose stock Module 6 tracks: STOCKED products that are not archived (inactive variants included). */
    @EntityGraph(attributePaths = {"product", "product.category"})
    @Query("select v from ProductVariant v join v.product p where"
            + " p.fulfilmentType = com.apgift.catalog.product.FulfilmentType.STOCKED"
            + " and p.status <> com.apgift.catalog.product.ProductStatus.ARCHIVED order by p.name, v.displayOrder, v.id")
    List<ProductVariant> findStockTrackableVariants();

    String PUBLIC_VARIANTS = " from ProductVariant v join v.product p join p.category c where v.active = true"
            + " and p.status = com.apgift.catalog.product.ProductStatus.ACTIVE and c.active = true"
            + " and (:categorySlug is null or c.slug = :categorySlug)";

    @Query("select distinct v.sizeLabel" + PUBLIC_VARIANTS + " and v.sizeLabel is not null order by v.sizeLabel")
    List<String> publicSizes(@Param("categorySlug") String categorySlug);

    @Query("select distinct v.colorLabel" + PUBLIC_VARIANTS + " and v.colorLabel is not null order by v.colorLabel")
    List<String> publicColors(@Param("categorySlug") String categorySlug);

    @Query("select min(v.price), max(v.price)" + PUBLIC_VARIANTS + " and v.price is not null")
    List<Object[]> publicPriceRange(@Param("categorySlug") String categorySlug);
}
