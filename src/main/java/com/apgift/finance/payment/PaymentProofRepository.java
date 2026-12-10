package com.apgift.finance.payment;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PaymentProofRepository extends JpaRepository<PaymentProof, Long> {

    Optional<PaymentProof> findByIdempotencyKey(String idempotencyKey);

    Optional<PaymentProof> findByPublicId(UUID publicId);

    List<PaymentProof> findByObligationIdOrderByCreatedAtDesc(Long obligationId);

    boolean existsByObligationIdAndStatus(Long obligationId, ProofStatus status);

    List<PaymentProof> findByStatusOrderByCreatedAtAsc(ProofStatus status);

    long countByStatus(ProofStatus status);

    List<PaymentProof> findByObligationIdInAndStatus(java.util.Collection<Long> obligationIds, ProofStatus status);

    @Query("""
            select count(p) > 0 from PaymentProof p where p.obligationId = :obligationId
            and lower(p.transactionReference) = lower(:reference) and p.status <> com.apgift.finance.payment.ProofStatus.REJECTED
            """)
    boolean referenceInUse(Long obligationId, String reference);
}
