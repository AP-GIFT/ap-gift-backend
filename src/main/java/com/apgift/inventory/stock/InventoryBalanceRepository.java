package com.apgift.inventory.stock;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InventoryBalanceRepository extends JpaRepository<InventoryBalance, Long> {

    Optional<InventoryBalance> findByVariantId(Long variantId);

    List<InventoryBalance> findByVariantIdIn(Collection<Long> variantIds);

    @Query("select b.id from InventoryBalance b where b.variantId in :ids order by b.variantId")
    List<Long> idsByVariantIds(@Param("ids") Collection<Long> variantIds);

    /** Row locks in variant id order, so concurrent callers never deadlock on each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from InventoryBalance b where b.variantId in :ids order by b.variantId")
    List<InventoryBalance> lockByVariantIds(@Param("ids") Collection<Long> variantIds);

    /** Creates the balance row if it does not exist yet; safe under concurrency. */
    @Modifying(flushAutomatically = true)
    @Query(value = "insert into inventory_balances (variant_id, product_id, low_stock_threshold, created_at, updated_at,"
            + " created_by, updated_by) values (:variantId, :productId, :threshold, now(), now(), :actor, :actor)"
            + " on conflict (variant_id) do nothing", nativeQuery = true)
    int insertIfMissing(@Param("variantId") long variantId, @Param("productId") long productId,
            @Param("threshold") int threshold, @Param("actor") String actor);
}
