package com.apgift.delivery.record;

import com.apgift.catalog.dashboard.DashboardData.DeliverySummary;
import com.apgift.catalog.dashboard.DashboardData.UpcomingDelivery;
import com.apgift.catalog.dashboard.DashboardSources;
import com.apgift.delivery.record.DeliveryDtos.DeliveryRow;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Module 2 dashboard (A02): open deliveries dated from today within the given number of days. */
@Component
public class DeliveryDashboardSource implements DashboardSources.Deliveries {

    private static final Set<String> DONE = Set.of("DELIVERED", "CANCELLED", "RETURNED");

    private final DeliveryService deliveries;

    public DeliveryDashboardSource(DeliveryService deliveries) {
        this.deliveries = deliveries;
    }

    @Override
    @Transactional(readOnly = true)
    public DeliverySummary upcoming(LocalDate today, int days, int limit) {
        LocalDate last = today.plusDays(Math.max(0, days));
        List<DeliveryRow> rows = deliveries.list(new DeliveryService.Filter(null, null, null, today, last)).rows()
                .stream().filter(r -> !DONE.contains(r.deliveryStatus())).toList();
        List<UpcomingDelivery> top = rows.stream()
                .sorted(Comparator.comparing(r -> r.confirmedDate() != null ? r.confirmedDate() : r.requestedDate()))
                .limit(Math.max(1, limit))
                .map(r -> new UpcomingDelivery(r.orderReference(),
                        r.confirmedDate() != null ? r.confirmedDate() : r.requestedDate(), r.deliveryStatusLabel()))
                .toList();
        return new DeliverySummary(rows.size(), top);
    }
}
