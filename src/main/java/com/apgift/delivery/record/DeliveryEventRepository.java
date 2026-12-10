package com.apgift.delivery.record;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeliveryEventRepository extends JpaRepository<DeliveryEvent, Long> {

    List<DeliveryEvent> findByDeliveryIdOrderByOccurredAtAscIdAsc(Long deliveryId);
}
