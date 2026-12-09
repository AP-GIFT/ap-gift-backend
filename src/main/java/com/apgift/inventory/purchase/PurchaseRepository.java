package com.apgift.inventory.purchase;

import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PurchaseRepository extends JpaRepository<Purchase, Long>, JpaSpecificationExecutor<Purchase> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Purchase p where p.id = :id")
    Optional<Purchase> lockById(@Param("id") Long id);

    @Query(value = "select nextval('purchase_reference_seq')", nativeQuery = true)
    long nextReferenceNumber();

    /** Per supplier: [supplierId, purchase count (not cancelled), total cost (not cancelled), last purchase date]. */
    @Query("select p.supplier.id, count(p), coalesce(sum(p.totalCost), 0), max(p.purchaseDate) from Purchase p"
            + " where p.supplier.id in :ids and p.receivingStatus <> com.apgift.inventory.purchase.ReceivingStatus.CANCELLED"
            + " group by p.supplier.id")
    List<Object[]> supplierTotals(@Param("ids") Collection<Long> supplierIds);

    long countByPurchaseDateBetween(LocalDate from, LocalDate to);

    long countByReceivingStatusIn(Collection<ReceivingStatus> statuses);

    @Query("select coalesce(sum(p.totalCost), 0) from Purchase p where p.receivingStatus <>"
            + " com.apgift.inventory.purchase.ReceivingStatus.CANCELLED"
            + " and (p.purchaseDate >= :from) and (p.purchaseDate <= :to)")
    BigDecimal valueBetween(@Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select coalesce(sum(p.totalCost), 0) from Purchase p where p.receivingStatus <>"
            + " com.apgift.inventory.purchase.ReceivingStatus.CANCELLED")
    BigDecimal totalValue();

    @Query("select p from Purchase p join fetch p.supplier where p.purchaseDate >= :from and p.purchaseDate <= :to"
            + " order by p.purchaseDate, p.id")
    List<Purchase> findInRange(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
