package com.apgift.personalization.cart;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CartRepository extends JpaRepository<Cart, Long> {

    @Query("select c from Cart c where c.guestTokenHash = :hash and c.status = com.apgift.personalization.cart.CartStatus.ACTIVE")
    Optional<Cart> findActiveGuest(@Param("hash") String hash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Cart c where c.guestTokenHash = :hash and c.status = com.apgift.personalization.cart.CartStatus.ACTIVE")
    Optional<Cart> lockActiveGuest(@Param("hash") String hash);

    @Query("select c from Cart c where c.customerUserId = :userId and c.status = com.apgift.personalization.cart.CartStatus.ACTIVE")
    Optional<Cart> findActiveForCustomer(@Param("userId") long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Cart c where c.customerUserId = :userId and c.status = com.apgift.personalization.cart.CartStatus.ACTIVE")
    Optional<Cart> lockActiveForCustomer(@Param("userId") long userId);

    /** Creates the customer's active cart unless one exists (safe under concurrent first requests). */
    @Modifying
    @Query(nativeQuery = true, value = """
            insert into carts (public_id, customer_user_id, status, revision, last_activity_at, created_at, updated_at)
            values (:publicId, :userId, 'ACTIVE', 0, :now, :now, :now)
            on conflict (customer_user_id) where status = 'ACTIVE' and customer_user_id is not null do nothing
            """)
    int insertCustomerCartIfMissing(@Param("publicId") UUID publicId, @Param("userId") long userId,
            @Param("now") Instant now);

    /** Moves bulk inquiries of a merged guest cart (Module 3 table). */
    @Modifying
    @Query(nativeQuery = true, value = "update bulk_inquiries set cart_id = :target where cart_id = :source")
    int moveBulkInquiries(@Param("source") Long source, @Param("target") Long target);
}
