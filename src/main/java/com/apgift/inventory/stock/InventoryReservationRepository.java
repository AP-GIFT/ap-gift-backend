package com.apgift.inventory.stock;

import jakarta.persistence.LockModeType;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InventoryReservationRepository extends JpaRepository<InventoryReservation, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from InventoryReservation r where r.referenceType = :type and r.referenceId = :id"
            + " order by r.variantId")
    List<InventoryReservation> lockByReference(@Param("type") String referenceType, @Param("id") String referenceId);

    List<InventoryReservation> findByReferenceTypeAndReferenceIdInOrderByVariantId(String referenceType,
            java.util.Collection<String> referenceIds);

    List<InventoryReservation> findByReferenceTypeAndReferenceIdOrderByVariantId(String referenceType,
            String referenceId);

    List<InventoryReservation> findByVariantIdAndStatusOrderByReservedAtDesc(Long variantId,
            ReservationStatus status);
}
