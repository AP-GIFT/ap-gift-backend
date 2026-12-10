package com.apgift.orders.order;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface OrderRepository extends JpaRepository<CustomerOrder, Long>, JpaSpecificationExecutor<CustomerOrder> {

    Optional<CustomerOrder> findByReference(String reference);

    Optional<CustomerOrder> findByReferenceAndCustomerId(String reference, Long customerId);

    List<CustomerOrder> findByCheckoutIdOrderByOrderType(UUID checkoutId);

    /** Row lock so status changes, cancellation and quotation confirmation run one at a time per order. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CustomerOrder o where o.reference = :reference")
    Optional<CustomerOrder> lockByReference(String reference);

    long countByOrderTypeAndStatusIn(OrderType orderType, java.util.Collection<OrderStatus> statuses);

    long countByPlacedAtGreaterThanEqualAndPlacedAtLessThan(Instant from, Instant to);

    List<CustomerOrder> findByOrderByPlacedAtDesc(Pageable pageable);

    /** Module 8 reports: orders confirmed in a period (same basis as Module 7 sales). */
    List<CustomerOrder> findByConfirmedAtGreaterThanEqualAndConfirmedAtLessThanOrderByConfirmedAtAsc(Instant from,
            Instant to);

    /** Module 8 delivery management: orders with a delivery destination in the given statuses. */
    List<CustomerOrder> findByDeliveryAreaIdIsNotNullAndStatusIn(java.util.Collection<OrderStatus> statuses);

    @Query(value = "select nextval('order_reference_seq')", nativeQuery = true)
    long nextReferenceNumber();
}
