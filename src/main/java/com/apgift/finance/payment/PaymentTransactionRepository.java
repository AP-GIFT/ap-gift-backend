package com.apgift.finance.payment;

import com.apgift.finance.api.PaymentMethod;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, Long> {

    boolean existsByPaymentMethodAndKindAndReference(PaymentMethod method, TransactionKind kind, String reference);

    Optional<PaymentTransaction> findByIdempotencyKey(String idempotencyKey);

    List<PaymentTransaction> findByObligationIdOrderByCreatedAtAsc(Long obligationId);

    List<PaymentTransaction> findByObligationIdIn(Collection<Long> obligationIds);

    boolean existsByObligationId(Long obligationId);

    List<PaymentTransaction> findByReceivedOnBetween(LocalDate from, LocalDate to);
}
