package com.apgift.finance.payment;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, Long> {

    Optional<PaymentTransaction> findByIdempotencyKey(String idempotencyKey);

    List<PaymentTransaction> findByObligationIdOrderByCreatedAtAsc(Long obligationId);

    List<PaymentTransaction> findByObligationIdIn(Collection<Long> obligationIds);

    boolean existsByObligationId(Long obligationId);

    List<PaymentTransaction> findByReceivedOnBetween(LocalDate from, LocalDate to);
}
