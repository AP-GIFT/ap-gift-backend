package com.apgift.inventory.stock;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StockMovementRepository extends JpaRepository<StockMovement, Long> {

    Page<StockMovement> findByVariantIdOrderByCreatedAtDescIdDesc(Long variantId, Pageable pageable);

    long countByReferenceTypeAndReferenceIdAndType(String referenceType, String referenceId, MovementType type);
}
