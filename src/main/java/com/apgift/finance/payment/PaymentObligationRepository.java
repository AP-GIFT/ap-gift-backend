package com.apgift.finance.payment;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface PaymentObligationRepository extends JpaRepository<PaymentObligation, Long>,
        JpaSpecificationExecutor<PaymentObligation> {

    List<PaymentObligation> findByStatusNot(com.apgift.finance.api.PaymentStatus status);

    List<PaymentObligation> findByCreatedAtGreaterThanEqualAndCreatedAtLessThan(Instant from, Instant to);


    Optional<PaymentObligation> findByOrderId(Long orderId);

    /** Order ids with the given stored (listing) status, for Module 4 owner order filters. */
    @Query("select o.orderId from PaymentObligation o where o.status = :status")
    List<Long> findOrderIdsByStatus(com.apgift.finance.api.PaymentStatus status);

    Optional<PaymentObligation> findByIdempotencyKey(String idempotencyKey);

    List<PaymentObligation> findByOrderIdIn(Collection<Long> orderIds);

    /** Row lock so concurrent payments and proofs on one order are applied one at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PaymentObligation o where o.orderId = :orderId")
    Optional<PaymentObligation> lockByOrderId(Long orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PaymentObligation o where o.orderReference = :reference")
    Optional<PaymentObligation> lockByOrderReference(String reference);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PaymentObligation o where o.id = :id")
    Optional<PaymentObligation> lockById(Long id);
}
