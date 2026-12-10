package com.apgift.finance.payable;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PayablePaymentRepository extends JpaRepository<PayablePayment, Long> {

    Optional<PayablePayment> findByIdempotencyKey(String idempotencyKey);

    List<PayablePayment> findByPurchaseIdOrderByCreatedAtAscIdAsc(Long purchaseId);

    List<PayablePayment> findByJobIdOrderByCreatedAtAscIdAsc(Long jobId);

    List<PayablePayment> findByPurchaseIdIn(Collection<Long> purchaseIds);

    List<PayablePayment> findByJobIdIn(Collection<Long> jobIds);

    List<PayablePayment> findByPayeeType(PayeeType payeeType);

    List<PayablePayment> findByPaidOnBetween(LocalDate from, LocalDate to);

    /** Serialises payments on one purchase or job inside the current transaction (PostgreSQL advisory lock). */
    @Query(value = "select cast(pg_advisory_xact_lock(:key) as text)", nativeQuery = true)
    String lock(@Param("key") long key);
}
