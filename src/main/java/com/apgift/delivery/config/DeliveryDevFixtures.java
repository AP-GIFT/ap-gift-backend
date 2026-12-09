package com.apgift.delivery.config;

import com.apgift.common.util.BusinessTime;
import com.apgift.delivery.area.DeliveryArea;
import com.apgift.delivery.area.DeliveryAreaRepository;
import com.apgift.delivery.calendar.BlockedDate;
import com.apgift.delivery.calendar.BlockedDateRepository;
import com.apgift.delivery.calendar.BlockedDateType;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Optional development fixtures (DELIVERY_DEV_FIXTURES=true). Every record is flagged dev_fixture and labelled
 * "[DEV FIXTURE]" so it is never mistaken for an approved area, charge or holiday. Runs only when no areas exist.
 */
@Component
public class DeliveryDevFixtures {

    private static final Logger log = LoggerFactory.getLogger(DeliveryDevFixtures.class);

    private final DeliveryProperties properties;
    private final DeliveryAreaRepository areas;
    private final BlockedDateRepository blockedDates;
    private final BusinessTime businessTime;

    public DeliveryDevFixtures(DeliveryProperties properties, DeliveryAreaRepository areas,
            BlockedDateRepository blockedDates, BusinessTime businessTime) {
        this.properties = properties;
        this.areas = areas;
        this.blockedDates = blockedDates;
        this.businessTime = businessTime;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void load() {
        if (!properties.devFixtures() || areas.count() > 0) {
            return;
        }
        String note = "Development fixture: example only, not an approved business value.";
        DeliveryArea town = new DeliveryArea(true);
        town.update("[DEV FIXTURE] Nearby town", "Kurunegala", "Kurunegala", new BigDecimal("350.00"), true, 0, true,
                note);
        DeliveryArea district = new DeliveryArea(true);
        district.update("[DEV FIXTURE] Colombo district", "Colombo", null, new BigDecimal("650.00"), false, 1, true,
                note);
        areas.save(town);
        areas.save(district);
        LocalDate closure = businessTime.today().plusDays(10);
        if (closure.getDayOfWeek() == DayOfWeek.SUNDAY) {
            closure = closure.plusDays(1);
        }
        if (!blockedDates.existsByDate(closure)) {
            blockedDates.save(new BlockedDate(closure, BlockedDateType.SHOP_CLOSURE,
                    "[DEV FIXTURE] Example shop closure", true));
        }
        log.warn("Delivery development fixtures added (2 example areas, 1 example closure). Not business values.");
    }
}
