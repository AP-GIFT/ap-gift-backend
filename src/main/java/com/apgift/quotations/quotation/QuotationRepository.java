package com.apgift.quotations.quotation;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface QuotationRepository extends JpaRepository<Quotation, Long> {

    List<Quotation> findByOrderIdOrderByVersionNumberDesc(Long orderId);

    Optional<Quotation> findFirstByOrderIdOrderByVersionNumberDesc(Long orderId);

    Optional<Quotation> findByOrderIdAndStatus(Long orderId, QuotationStatus status);

    List<Quotation> findByOrderIdAndStatusIn(Long orderId, List<QuotationStatus> statuses);

    /** Row lock: decisions, sending and revisions on one quotation run one at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select q from Quotation q where q.id = :id")
    Optional<Quotation> lockById(Long id);

    /** Locks every version of an order (send and decision paths take the same lock order). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select q from Quotation q where q.orderId = :orderId order by q.versionNumber")
    List<Quotation> lockAllForOrder(Long orderId);

    long countByStatus(QuotationStatus status);

    /** Order id only (no entity is loaded, so the following row locks always read fresh state). */
    @Query("select q.orderId from Quotation q where q.id = :id")
    Optional<Long> findOrderIdById(Long id);
}
