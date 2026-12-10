package com.apgift.delivery.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Map;

/**
 * Pure delivery-calendar rules (no database), so they are easy to test and identical for every caller.
 *
 * <p>A working day is a day the shop prepares and delivers: never an owner-blocked (shop closure) date; a Sunday
 * only when Sunday deliveries are on; a public holiday (an owner-entered calendar date) only when public-holiday
 * deliveries are on; a Saturday only when Saturday deliveries are on. The earliest delivery date is the N-th working
 * day after today (today, the order date, never counts), where N is the required lead time.
 *
 * @param today                   business date in Asia/Colombo
 * @param saturdayDeliveries      whether Saturdays are working and delivery days
 * @param sundayDeliveries        whether Sundays are working and delivery days
 * @param publicHolidayDeliveries whether public-holiday calendar dates are working and delivery days
 * @param closures                public holidays and blocked dates by date
 * @param horizonDays             last bookable date = today + horizonDays
 */
public record DeliveryCalendar(LocalDate today, boolean saturdayDeliveries, boolean sundayDeliveries,
        boolean publicHolidayDeliveries, Map<LocalDate, BlockedDateType> closures, int horizonDays) {

    public DeliveryCalendar {
        closures = Map.copyOf(closures);
    }

    /** Calendar with the default rules: no Sunday and no public-holiday deliveries. */
    public DeliveryCalendar(LocalDate today, boolean saturdayDeliveries, Map<LocalDate, BlockedDateType> closures,
            int horizonDays) {
        this(today, saturdayDeliveries, false, false, closures, horizonDays);
    }

    /** Closure reason for a date, or null when it is a working day. Lead time is not considered. */
    public DayStatus closure(LocalDate date) {
        if (!sundayDeliveries && date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            return DayStatus.SUNDAY;
        }
        BlockedDateType closed = closures.get(date);
        if (!publicHolidayDeliveries && closed == BlockedDateType.PUBLIC_HOLIDAY) {
            return DayStatus.PUBLIC_HOLIDAY;
        }
        if (closed == BlockedDateType.SHOP_CLOSURE) { // always closed, whatever the day settings
            return DayStatus.BLOCKED;
        }
        if (!saturdayDeliveries && date.getDayOfWeek() == DayOfWeek.SATURDAY) {
            return DayStatus.SATURDAY_CLOSED;
        }
        return null;
    }

    /** Same calendar with Saturdays, Sundays and public holidays open; blocked (shop-closure) dates stay closed. */
    public DeliveryCalendar withAllWeekdaysAndHolidaysOpen() {
        return new DeliveryCalendar(today, true, true, true, closures, horizonDays);
    }

    public boolean isWorkingDay(LocalDate date) {
        return closure(date) == null;
    }

    /** The {@code workingDays}-th working day after today (at least 1). */
    public LocalDate earliestDate(int workingDays) {
        int needed = Math.max(1, workingDays);
        LocalDate date = today;
        int counted = 0;
        int guard = 0;
        while (counted < needed) {
            date = date.plusDays(1);
            if (isWorkingDay(date)) {
                counted++;
            }
            if (++guard > 3660) {
                throw new IllegalStateException("No working days found in the next ten years");
            }
        }
        return date;
    }

    public LocalDate lastBookableDate() {
        return today.plusDays(horizonDays);
    }

    /** Full status of a date for a customer request that needs {@code workingDays} of lead time. */
    public DayStatus status(LocalDate date, int workingDays) {
        if (date.isBefore(today)) {
            return DayStatus.PAST;
        }
        if (date.equals(today)) {
            return DayStatus.ORDER_DATE;
        }
        DayStatus closure = closure(date);
        if (closure != null) {
            return closure;
        }
        if (date.isBefore(earliestDate(workingDays))) {
            return DayStatus.LEAD_TIME;
        }
        if (date.isAfter(lastBookableDate())) {
            return DayStatus.BEYOND_HORIZON;
        }
        return DayStatus.AVAILABLE;
    }

    /**
     * Status for an owner-confirmed date: calendar closures, past dates and the booking horizon apply, but the
     * customer lead time does not (the owner may knowingly confirm sooner, never on a closed day).
     */
    public DayStatus confirmedStatus(LocalDate date) {
        if (date.isBefore(today)) {
            return DayStatus.PAST;
        }
        if (date.equals(today)) {
            return DayStatus.ORDER_DATE;
        }
        DayStatus closure = closure(date);
        if (closure != null) {
            return closure;
        }
        return date.isAfter(lastBookableDate()) ? DayStatus.BEYOND_HORIZON : DayStatus.AVAILABLE;
    }
}
