package com.apgift.orders.order;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface CheckoutRequestRepository extends JpaRepository<CheckoutRequestRecord, Long> {

    /**
     * Claims the key. Returns 0 when the key already exists; a concurrent request with the same key waits here until
     * the first transaction commits or rolls back.
     */
    @Modifying
    @Query(value = """
            insert into checkout_requests (customer_id, idempotency_key, request_hash, checkout_id, completed, created_at)
            values (:customerId, :key, :hash, :checkoutId, false, :now)
            on conflict (customer_id, idempotency_key) do nothing
            """, nativeQuery = true)
    int claim(long customerId, String key, String hash, UUID checkoutId, Instant now);

    Optional<CheckoutRequestRecord> findByCustomerIdAndIdempotencyKey(Long customerId, String idempotencyKey);
}
