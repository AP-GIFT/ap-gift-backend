package com.apgift.delivery.settings;

import com.apgift.common.audit.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Arrays;
import java.util.List;

/**
 * The single delivery settings row (id 1). Saturdays, Sundays and public holidays (owner-entered calendar dates) are
 * each switchable; Sundays and public holidays are off by default. Shop-closure dates are never deliverable.
 */
@Entity
@Table(name = "delivery_settings")
public class DeliverySettings extends AuditableEntity {

    public static final short ID = 1;

    @Id
    private Short id;

    @Column(name = "min_lead_working_days", nullable = false)
    private int minLeadWorkingDays;

    @Column(name = "saturday_deliveries", nullable = false)
    private boolean saturdayDeliveries;

    @Column(name = "sunday_deliveries", nullable = false)
    private boolean sundayDeliveries;

    @Column(name = "public_holiday_deliveries", nullable = false)
    private boolean publicHolidayDeliveries;

    @Column(name = "booking_horizon_days", nullable = false)
    private int bookingHorizonDays;

    @Column(name = "nearby_only_category_slugs", nullable = false, length = 500)
    private String nearbyOnlyCategorySlugs;

    protected DeliverySettings() {
    }

    public void update(int minLeadWorkingDays, boolean saturdayDeliveries, boolean sundayDeliveries,
            boolean publicHolidayDeliveries, int bookingHorizonDays, List<String> nearbyOnlyCategorySlugs) {
        this.minLeadWorkingDays = minLeadWorkingDays;
        this.saturdayDeliveries = saturdayDeliveries;
        this.sundayDeliveries = sundayDeliveries;
        this.publicHolidayDeliveries = publicHolidayDeliveries;
        this.bookingHorizonDays = bookingHorizonDays;
        this.nearbyOnlyCategorySlugs = String.join(",", nearbyOnlyCategorySlugs);
    }

    public int getMinLeadWorkingDays() {
        return minLeadWorkingDays;
    }

    public boolean isSaturdayDeliveries() {
        return saturdayDeliveries;
    }

    public boolean isSundayDeliveries() {
        return sundayDeliveries;
    }

    public boolean isPublicHolidayDeliveries() {
        return publicHolidayDeliveries;
    }

    public int getBookingHorizonDays() {
        return bookingHorizonDays;
    }

    public List<String> getNearbyOnlyCategorySlugs() {
        return Arrays.stream(nearbyOnlyCategorySlugs.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .toList();
    }
}
