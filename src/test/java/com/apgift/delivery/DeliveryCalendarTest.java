package com.apgift.delivery;

import static org.assertj.core.api.Assertions.assertThat;

import com.apgift.delivery.calendar.BlockedDateType;
import com.apgift.delivery.calendar.DayStatus;
import com.apgift.delivery.calendar.DeliveryCalendar;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Working-day rules, using the Figma C07 example month (order placed Tuesday 1 December 2026). */
class DeliveryCalendarTest {

    private static final LocalDate TUE_1 = LocalDate.of(2026, 12, 1);
    private static final Map<LocalDate, BlockedDateType> CLOSURES = Map.of(
            LocalDate.of(2026, 12, 4), BlockedDateType.PUBLIC_HOLIDAY,
            LocalDate.of(2026, 12, 7), BlockedDateType.SHOP_CLOSURE);

    private static DeliveryCalendar calendar(boolean saturdays) {
        return new DeliveryCalendar(TUE_1, saturdays, CLOSURES, 90);
    }

    @Test
    void orderDateNeverCountsAndHolidaysAreSkipped() {
        // Working days after Tue 1: Wed 2, Thu 3, (Fri 4 holiday), Sat 5 -> third working day is Sat 5.
        assertThat(calendar(true).earliestDate(3)).isEqualTo(LocalDate.of(2026, 12, 5));
    }

    @Test
    void saturdaysOffSkipsSaturdaySundayAndBlockedDates() {
        // Wed 2, Thu 3, (Fri 4 holiday, Sat 5 off, Sun 6, Mon 7 blocked), Tue 8.
        assertThat(calendar(false).earliestDate(3)).isEqualTo(LocalDate.of(2026, 12, 8));
        assertThat(calendar(false).status(LocalDate.of(2026, 12, 5), 3)).isEqualTo(DayStatus.SATURDAY_CLOSED);
    }

    @Test
    void reportsEachReasonLikeTheFigmaLegend() {
        DeliveryCalendar c = calendar(true);
        assertThat(c.status(TUE_1.minusDays(1), 3)).isEqualTo(DayStatus.PAST);
        assertThat(c.status(TUE_1, 3)).isEqualTo(DayStatus.ORDER_DATE);
        assertThat(c.status(LocalDate.of(2026, 12, 2), 3)).isEqualTo(DayStatus.LEAD_TIME);
        assertThat(c.status(LocalDate.of(2026, 12, 3), 3)).isEqualTo(DayStatus.LEAD_TIME);
        assertThat(c.status(LocalDate.of(2026, 12, 4), 3)).isEqualTo(DayStatus.PUBLIC_HOLIDAY);
        assertThat(c.status(LocalDate.of(2026, 12, 5), 3)).isEqualTo(DayStatus.AVAILABLE);
        assertThat(c.status(LocalDate.of(2026, 12, 6), 3)).isEqualTo(DayStatus.SUNDAY);
        assertThat(c.status(LocalDate.of(2026, 12, 7), 3)).isEqualTo(DayStatus.BLOCKED);
        assertThat(c.status(LocalDate.of(2026, 12, 8), 3)).isEqualTo(DayStatus.AVAILABLE);
        assertThat(c.status(LocalDate.of(2026, 12, 13), 3)).isEqualTo(DayStatus.SUNDAY);
    }

    @Test
    void longerPreparationMovesTheEarliestDate() {
        DeliveryCalendar c = calendar(true);
        // 5 working days: 2, 3, 5, 8, 9 (4 holiday, 6 Sunday, 7 blocked).
        assertThat(c.earliestDate(5)).isEqualTo(LocalDate.of(2026, 12, 9));
        assertThat(c.status(LocalDate.of(2026, 12, 8), 5)).isEqualTo(DayStatus.LEAD_TIME);
        assertThat(c.status(LocalDate.of(2026, 12, 9), 5)).isEqualTo(DayStatus.AVAILABLE);
    }

    @Test
    void sundayIsNeverAvailableEvenFarAhead() {
        assertThat(calendar(true).status(LocalDate.of(2027, 1, 3), 3)).isEqualTo(DayStatus.SUNDAY);
    }

    @Test
    void bookingHorizonLimitsRequestsAndConfirmations() {
        DeliveryCalendar c = new DeliveryCalendar(TUE_1, true, Map.of(), 14);
        assertThat(c.status(TUE_1.plusDays(14), 3)).isEqualTo(DayStatus.AVAILABLE);
        assertThat(c.status(TUE_1.plusDays(15), 3)).isEqualTo(DayStatus.BEYOND_HORIZON);
        assertThat(c.confirmedStatus(TUE_1.plusDays(15))).isEqualTo(DayStatus.BEYOND_HORIZON);
    }

    @Test
    void ownerConfirmedDateIgnoresLeadTimeButNotClosures() {
        DeliveryCalendar c = calendar(true);
        assertThat(c.confirmedStatus(LocalDate.of(2026, 12, 2))).isEqualTo(DayStatus.AVAILABLE);
        assertThat(c.confirmedStatus(LocalDate.of(2026, 12, 4))).isEqualTo(DayStatus.PUBLIC_HOLIDAY);
        assertThat(c.confirmedStatus(LocalDate.of(2026, 12, 6))).isEqualTo(DayStatus.SUNDAY);
        assertThat(c.confirmedStatus(TUE_1)).isEqualTo(DayStatus.ORDER_DATE);
    }

    @Test
    void leadTimeIsAtLeastOneWorkingDay() {
        assertThat(calendar(true).earliestDate(0)).isEqualTo(LocalDate.of(2026, 12, 2));
    }

    // Owner-configurable Sundays and public holidays

    private static DeliveryCalendar calendar(boolean saturdays, boolean sundays, boolean holidays) {
        return new DeliveryCalendar(TUE_1, saturdays, sundays, holidays, CLOSURES, 90);
    }

    @Test
    void sundaysAndHolidaysAreClosedByDefault() {
        DeliveryCalendar defaults = calendar(true);
        assertThat(defaults.sundayDeliveries()).isFalse();
        assertThat(defaults.publicHolidayDeliveries()).isFalse();
        assertThat(defaults).isEqualTo(calendar(true, false, false));
    }

    @Test
    void sundayDeliveriesOnMakesSundaysWorkingDays() {
        DeliveryCalendar c = calendar(true, true, false);
        assertThat(c.status(LocalDate.of(2026, 12, 6), 3)).isEqualTo(DayStatus.AVAILABLE);
        assertThat(c.confirmedStatus(LocalDate.of(2026, 12, 6))).isEqualTo(DayStatus.AVAILABLE);
        assertThat(c.status(LocalDate.of(2026, 12, 4), 3)).isEqualTo(DayStatus.PUBLIC_HOLIDAY);
        // 5 working days: 2, 3, 5, 6, 8 (4 holiday, 7 blocked).
        assertThat(c.earliestDate(5)).isEqualTo(LocalDate.of(2026, 12, 8));
    }

    @Test
    void publicHolidayDeliveriesOnOpensHolidayDatesOnly() {
        DeliveryCalendar c = calendar(true, false, true);
        // 3 working days: 2, 3, 4 (holiday now open).
        assertThat(c.earliestDate(3)).isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(c.status(LocalDate.of(2026, 12, 4), 3)).isEqualTo(DayStatus.AVAILABLE);
        assertThat(c.status(LocalDate.of(2026, 12, 6), 3)).isEqualTo(DayStatus.SUNDAY);
    }

    @Test
    void blockedDatesStayClosedWhateverTheDaySettings() {
        DeliveryCalendar allOpen = calendar(true, true, true);
        assertThat(allOpen.status(LocalDate.of(2026, 12, 7), 3)).isEqualTo(DayStatus.BLOCKED);
        assertThat(allOpen.confirmedStatus(LocalDate.of(2026, 12, 7))).isEqualTo(DayStatus.BLOCKED);
        DeliveryCalendar blockedSunday = new DeliveryCalendar(TUE_1, true, true, true,
                Map.of(LocalDate.of(2026, 12, 13), BlockedDateType.SHOP_CLOSURE), 90);
        assertThat(blockedSunday.status(LocalDate.of(2026, 12, 13), 3)).isEqualTo(DayStatus.BLOCKED);
        assertThat(calendar(true).withAllWeekdaysAndHolidaysOpen().confirmedStatus(LocalDate.of(2026, 12, 7)))
                .isEqualTo(DayStatus.BLOCKED);
    }

    @Test
    void saturdaySettingStillAppliesWhenSundaysAndHolidaysAreOn() {
        DeliveryCalendar c = calendar(false, true, true);
        assertThat(c.status(LocalDate.of(2026, 12, 5), 3)).isEqualTo(DayStatus.SATURDAY_CLOSED);
        assertThat(c.status(LocalDate.of(2026, 12, 6), 3)).isEqualTo(DayStatus.AVAILABLE);
    }
}
