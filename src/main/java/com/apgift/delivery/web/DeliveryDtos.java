package com.apgift.delivery.web;

import com.apgift.delivery.api.DeliveryContracts.AreaView;
import com.apgift.delivery.api.DeliveryContracts.PreparationNote;
import com.apgift.delivery.calendar.BlockedDateType;
import com.apgift.delivery.calendar.DayStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** HTTP request and response bodies for Module 8 Part A. */
public final class DeliveryDtos {

    private DeliveryDtos() {
    }

    // Public availability (C07)

    /** {@code sundaysUnavailable}/{@code publicHolidaysUnavailable} are kept for older clients (= !the setting). */
    public record CalendarRules(int minLeadWorkingDays, boolean saturdayDeliveries, boolean sundayDeliveries,
            boolean publicHolidayDeliveries, boolean sundaysUnavailable, boolean publicHolidaysUnavailable,
            int bookingHorizonDays, LocalDate lastBookableDate) {
    }

    /** Destination check for the chosen area; eligible is null when no area was given. */
    public record DestinationResult(AreaView area, Boolean eligible, String code, String message,
            BigDecimal deliveryCharge, String currency) {
    }

    /** One date; {@code reason} names the holiday, other closures use a generic label. */
    public record DayResponse(LocalDate date, boolean available, DayStatus status, String label, String reason) {
    }

    public record AvailabilityResponse(String timeZone, LocalDate today, LocalDate from, LocalDate to,
            CalendarRules rules, int requiredWorkingDays, LocalDate earliestDate, List<PreparationNote> preparation,
            boolean nearbyOnlyItems, DestinationResult destination, boolean holidayCalendarConfigured,
            List<DayResponse> days) {
    }

    // Owner settings (A14)

    /** {@code sundaysUnavailable}/{@code publicHolidaysUnavailable} are kept for older clients (= !the setting). */
    public record DeliverySettingsResponse(int minLeadWorkingDays, boolean saturdayDeliveries,
            boolean sundayDeliveries, boolean publicHolidayDeliveries, int bookingHorizonDays,
            List<String> nearbyOnlyCategorySlugs, boolean sundaysUnavailable, boolean publicHolidaysUnavailable,
            long version, Instant updatedAt, String updatedBy,
            List<AreaResponse> areas, List<BlockedDateResponse> blockedDates, List<String> warnings) {
    }

    /** PATCH body: omitted fields keep their value; version is required (409 STALE_DATA when outdated). */
    public record DeliverySettingsPatch(
            @Min(1) @Max(30) Integer minLeadWorkingDays,
            Boolean saturdayDeliveries,
            Boolean sundayDeliveries,
            Boolean publicHolidayDeliveries,
            @Min(14) @Max(365) Integer bookingHorizonDays,
            @Size(max = 20) List<@NotBlank @Pattern(regexp = "^[a-z0-9]+(-[a-z0-9]+)*$",
                    message = "must be a category slug") String> nearbyOnlyCategorySlugs,
            @NotNull Long version) {
    }

    public record AreaRequest(
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Size(max = 60) String district,
            @Size(max = 80) String town,
            @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal deliveryCharge,
            boolean cakeDeliveryAllowed,
            @Min(0) @Max(30) Integer extraLeadWorkingDays,
            Boolean active,
            @Size(max = 300) String notes,
            Long version) {
    }

    public record AreaResponse(long id, String name, String district, String town, BigDecimal deliveryCharge,
            String currency, boolean cakeDeliveryAllowed, int extraLeadWorkingDays, boolean active, String notes,
            boolean devFixture, long version) {
    }

    public record BlockedDateRequest(
            @NotNull LocalDate date,
            @NotNull BlockedDateType type,
            @NotBlank @Size(max = 160) String reason) {
    }

    public record BlockedDateResponse(long id, LocalDate date, BlockedDateType type, String reason,
            boolean devFixture) {
    }
}
