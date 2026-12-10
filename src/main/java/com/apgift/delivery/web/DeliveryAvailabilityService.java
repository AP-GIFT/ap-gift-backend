package com.apgift.delivery.web;

import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.util.BusinessTime;
import com.apgift.delivery.api.DeliveryContracts.AreaView;
import com.apgift.delivery.api.DeliveryContracts.DeliveryCheck;
import com.apgift.delivery.api.DeliveryValidationService;
import com.apgift.delivery.api.DeliveryValidationService.Requirements;
import com.apgift.delivery.calendar.BlockedDate;
import com.apgift.delivery.calendar.BlockedDateRepository;
import com.apgift.delivery.calendar.BlockedDateType;
import com.apgift.delivery.calendar.DayStatus;
import com.apgift.delivery.calendar.DeliveryCalendar;
import com.apgift.delivery.settings.DeliverySettings;
import com.apgift.delivery.settings.DeliverySettingsRepository;
import com.apgift.delivery.web.DeliveryDtos.AvailabilityResponse;
import com.apgift.delivery.web.DeliveryDtos.CalendarRules;
import com.apgift.delivery.web.DeliveryDtos.DayResponse;
import com.apgift.delivery.web.DeliveryDtos.DestinationResult;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Builds the public delivery calendar (Figma C07) from the same rules as {@link DeliveryValidationService}. */
@Service
@Transactional(readOnly = true)
public class DeliveryAvailabilityService {

    static final int DEFAULT_DAYS = 42;
    static final int MAX_DAYS = 93;

    private final DeliveryValidationService validation;
    private final DeliverySettingsRepository settings;
    private final BlockedDateRepository blockedDates;
    private final BusinessTime businessTime;

    public DeliveryAvailabilityService(DeliveryValidationService validation, DeliverySettingsRepository settings,
            BlockedDateRepository blockedDates, BusinessTime businessTime) {
        this.validation = validation;
        this.settings = settings;
        this.blockedDates = blockedDates;
        this.businessTime = businessTime;
    }

    public AvailabilityResponse availability(LocalDate from, LocalDate to, Long areaId, String district, String town,
            List<Long> variantIds, List<Long> productIds, int extraPreparationDays) {
        LocalDate today = businessTime.today();
        LocalDate start = from == null ? today : from;
        LocalDate end = to == null ? start.plusDays(DEFAULT_DAYS - 1) : to;
        if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) >= MAX_DAYS) {
            throw new BusinessRuleException("DELIVERY_RANGE_INVALID",
                    "Choose a date range of 1 to " + MAX_DAYS + " days.");
        }
        if (extraPreparationDays < 0 || extraPreparationDays > 60) {
            throw new BusinessRuleException("DELIVERY_RANGE_INVALID", "Extra preparation days must be 0 to 60.");
        }
        DeliverySettings current = settings.current();
        Requirements requirements = validation.requirements(variantIds, productIds, extraPreparationDays, true);
        DestinationResult destination = destination(areaId, district, town, variantIds, productIds, requirements);
        int workingDays = requirements.workingDays()
                + (destination.area() != null && Boolean.TRUE.equals(destination.eligible())
                        ? destination.area().extraLeadWorkingDays() : 0);

        DeliveryCalendar calendar = validation.calendar();
        Map<LocalDate, String> holidayNames = new HashMap<>();
        for (BlockedDate blocked : blockedDates.findByDateBetweenOrderByDateAsc(start, end)) {
            if (blocked.getType() == BlockedDateType.PUBLIC_HOLIDAY) {
                holidayNames.put(blocked.getDate(), blocked.getReason());
            }
        }
        List<DayResponse> days = new ArrayList<>();
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            DayStatus status = calendar.status(d, workingDays);
            days.add(new DayResponse(d, status == DayStatus.AVAILABLE, status, status.label(),
                    status == DayStatus.PUBLIC_HOLIDAY ? holidayNames.get(d) : null));
        }
        boolean holidaysConfigured = blockedDates.existsByTypeAndDateBetween(BlockedDateType.PUBLIC_HOLIDAY, today,
                calendar.lastBookableDate());
        CalendarRules rules = new CalendarRules(current.getMinLeadWorkingDays(), current.isSaturdayDeliveries(),
                calendar.sundayDeliveries(), calendar.publicHolidayDeliveries(), !calendar.sundayDeliveries(),
                !calendar.publicHolidayDeliveries(), current.getBookingHorizonDays(), calendar.lastBookableDate());
        return new AvailabilityResponse(businessTime.zone().getId(), today, start, end, rules, workingDays,
                calendar.earliestDate(workingDays), requirements.notes(), requirements.nearbyOnly(), destination,
                holidaysConfigured, days);
    }

    private DestinationResult destination(Long areaId, String district, String town, List<Long> variantIds,
            List<Long> productIds, Requirements requirements) {
        if (areaId == null && (district == null || district.isBlank())) {
            return new DestinationResult(null, null, null, null, null, DeliveryValidationService.CURRENCY);
        }
        AreaView known = areaId == null ? null : validation.findArea(areaId).filter(AreaView::active).orElse(null);
        try {
            AreaView area = validation.requireDestination(
                    new DeliveryCheck(areaId, district, town, null, variantIds, productIds, 0), requirements);
            return new DestinationResult(area, true, null, null, area.deliveryCharge(),
                    DeliveryValidationService.CURRENCY);
        } catch (ApiException e) {
            return new DestinationResult(known, false, e.getCode(), e.getMessage(), null,
                    DeliveryValidationService.CURRENCY);
        }
    }
}
