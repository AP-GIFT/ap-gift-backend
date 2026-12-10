package com.apgift.inventory.stock;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StockMovementRepository extends JpaRepository<StockMovement, Long> {

    Page<StockMovement> findByVariantIdOrderByCreatedAtDescIdDesc(Long variantId, Pageable pageable);

    /** Module 8 inventory report: movement count and quantity changes per type in [from, to). */
    @org.springframework.data.jpa.repository.Query("select m.type, count(m), coalesce(sum(m.onHandChange), 0),"
            + " coalesce(sum(m.reservedChange), 0) from StockMovement m"
            + " where m.createdAt >= :from and m.createdAt < :to group by m.type")
    java.util.List<Object[]> totalsByType(java.time.Instant from, java.time.Instant to);

    long countByReferenceTypeAndReferenceIdAndType(String referenceType, String referenceId, MovementType type);
}
