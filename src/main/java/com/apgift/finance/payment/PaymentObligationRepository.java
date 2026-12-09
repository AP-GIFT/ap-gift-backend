package com.apgift.finance.payment;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface PaymentObligationRepository extends JpaRepository<PaymentObligation, Long> {

    Optional<PaymentObligation> findByOrderId(Long orderId);

    Optional<PaymentObligation> findByIdempotencyKey(String idempotencyKey);

    List<PaymentObligation> findByOrderIdIn(Collection<Long> orderIds);

    /** Row lock so concurrent payments and proofs on one order are applied one at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PaymentObligation o where o.orderId = :orderId")
    Optional<PaymentObligation> lockByOrderId(Long orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PaymentObligation o where o.id = :id")
    Optional<PaymentObligation> lockById(Long id);
}
