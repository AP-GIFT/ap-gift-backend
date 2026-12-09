package com.apgift.catalog.product;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

public interface ProductRepository extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {

    Optional<Product> findBySlug(String slug);

    boolean existsBySlug(String slug);

    long countByStatus(ProductStatus status);

    long countByCategoryIdAndStatusNot(Long categoryId, ProductStatus status);

    @Query("select count(p) from Product p where p.status <> com.apgift.catalog.product.ProductStatus.ARCHIVED"
            + " and p.pricingMode = com.apgift.catalog.product.PricingMode.QUOTATION_REQUIRED")
    long countQuotationProducts();

    @Query("select count(distinct p) from Product p join p.customizationFields f"
            + " where p.status <> com.apgift.catalog.product.ProductStatus.ARCHIVED")
    long countPersonalisableProducts();

    @Query("select p.category.id, count(p) from Product p where p.status = com.apgift.catalog.product.ProductStatus.ACTIVE"
            + " group by p.category.id")
    List<Object[]> countActiveByCategory();
}
