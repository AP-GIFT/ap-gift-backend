package com.apgift.delivery.settings;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.exception.ResourceNotFoundException;
import com.apgift.common.util.BusinessTime;
import com.apgift.delivery.area.DeliveryArea;
import com.apgift.delivery.area.DeliveryAreaRepository;
import com.apgift.delivery.calendar.BlockedDate;
import com.apgift.delivery.calendar.BlockedDateRepository;
import com.apgift.delivery.calendar.BlockedDateType;
import com.apgift.delivery.web.DeliveryDtos.AreaRequest;
import com.apgift.delivery.web.DeliveryDtos.AreaResponse;
import com.apgift.delivery.web.DeliveryDtos.BlockedDateRequest;
import com.apgift.delivery.web.DeliveryDtos.BlockedDateResponse;
import com.apgift.delivery.web.DeliveryDtos.DeliverySettingsPatch;
import com.apgift.delivery.web.DeliveryDtos.DeliverySettingsResponse;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owner delivery settings (Figma A14 Delivery Settings tab): scheduling rules, delivery areas and charges, public
 * holidays and blocked dates. Changes affect new availability checks only; saved orders keep their snapshots.
 */
@Service
public class DeliverySettingsService {

    private static final String STALE = "This record was changed by someone else. Reload and try again.";

    private final DeliverySettingsRepository settings;
    private final DeliveryAreaRepository areas;
    private final BlockedDateRepository blockedDates;
    private final BusinessTime businessTime;
    private final AuditLogService audit;

    public DeliverySettingsService(DeliverySettingsRepository settings, DeliveryAreaRepository areas,
            BlockedDateRepository blockedDates, BusinessTime businessTime, AuditLogService audit) {
        this.settings = settings;
        this.areas = areas;
        this.blockedDates = blockedDates;
        this.businessTime = businessTime;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public DeliverySettingsResponse get() {
        DeliverySettings s = settings.current();
        LocalDate today = businessTime.today();
        List<AreaResponse> areaList = areas.findAllByOrderByDistrictAscNameAsc().stream()
                .map(DeliverySettingsService::toResponse).toList();
        List<BlockedDateResponse> dates = blockedDates.findByDateGreaterThanEqualOrderByDateAsc(today).stream()
                .map(DeliverySettingsService::toResponse).toList();
        List<String> warnings = new ArrayList<>();
        if (areaList.stream().noneMatch(AreaResponse::active)) {
            warnings.add("No active delivery areas: customers cannot choose a delivery destination yet.");
        }
        if (areaList.stream().filter(AreaResponse::active).noneMatch(AreaResponse::cakeDeliveryAllowed)) {
            warnings.add("No nearby areas are approved for customized cakes, so cakes cannot be delivered.");
        }
        boolean holidaysRecorded = blockedDates.existsByTypeAndDateBetween(BlockedDateType.PUBLIC_HOLIDAY, today,
                today.plusDays(s.getBookingHorizonDays()));
        if (!s.isPublicHolidayDeliveries() && !holidaysRecorded) {
            warnings.add("No public holidays are recorded for the booking period. Add the official holiday dates.");
        }
        if (areaList.stream().anyMatch(AreaResponse::devFixture) || dates.stream()
                .anyMatch(BlockedDateResponse::devFixture)) {
            warnings.add("Development fixtures are present. They are examples, not approved business values.");
        }
        return new DeliverySettingsResponse(s.getMinLeadWorkingDays(), s.isSaturdayDeliveries(),
                s.isSundayDeliveries(), s.isPublicHolidayDeliveries(), s.getBookingHorizonDays(),
                s.getNearbyOnlyCategorySlugs(), !s.isSundayDeliveries(), !s.isPublicHolidayDeliveries(), s.getVersion(),
                s.getUpdatedAt(), s.getUpdatedBy(), areaList, dates, warnings);
    }

    @Transactional
    public DeliverySettingsResponse update(DeliverySettingsPatch patch) {
        DeliverySettings s = settings.current();
        if (patch.version() != s.getVersion()) {
            throw new ConflictException("STALE_DATA", STALE);
        }
        Map<String, Object> before = snapshot(s);
        s.update(patch.minLeadWorkingDays() == null ? s.getMinLeadWorkingDays() : patch.minLeadWorkingDays(),
                patch.saturdayDeliveries() == null ? s.isSaturdayDeliveries() : patch.saturdayDeliveries(),
                patch.sundayDeliveries() == null ? s.isSundayDeliveries() : patch.sundayDeliveries(),
                patch.publicHolidayDeliveries() == null ? s.isPublicHolidayDeliveries()
                        : patch.publicHolidayDeliveries(),
                patch.bookingHorizonDays() == null ? s.getBookingHorizonDays() : patch.bookingHorizonDays(),
                patch.nearbyOnlyCategorySlugs() == null ? s.getNearbyOnlyCategorySlugs()
                        : patch.nearbyOnlyCategorySlugs().stream().map(String::trim).distinct().toList());
        settings.saveAndFlush(s);
        audit.record("DELIVERY_SETTINGS_UPDATED", "DELIVERY_SETTINGS", DeliverySettings.ID,
                Map.of("before", before, "after", snapshot(s)));
        return get();
    }

    private static Map<String, Object> snapshot(DeliverySettings s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("minLeadWorkingDays", s.getMinLeadWorkingDays());
        m.put("saturdayDeliveries", s.isSaturdayDeliveries());
        m.put("sundayDeliveries", s.isSundayDeliveries());
        m.put("publicHolidayDeliveries", s.isPublicHolidayDeliveries());
        m.put("bookingHorizonDays", s.getBookingHorizonDays());
        m.put("nearbyOnlyCategorySlugs", s.getNearbyOnlyCategorySlugs());
        return m;
    }

    // Areas

    @Transactional(readOnly = true)
    public List<AreaResponse> listAreas() {
        return areas.findAllByOrderByDistrictAscNameAsc().stream().map(DeliverySettingsService::toResponse).toList();
    }

    @Transactional
    public AreaResponse createArea(AreaRequest request) {
        return saveArea(new DeliveryArea(false), request, null);
    }

    @Transactional
    public AreaResponse updateArea(long id, AreaRequest request) {
        DeliveryArea area = areas.findById(id).orElseThrow(() -> new ResourceNotFoundException("Delivery area", id));
        if (request.version() == null) {
            throw new BusinessRuleException("VERSION_REQUIRED", "Reload the delivery area and try again.");
        }
        if (request.version() != area.getVersion()) {
            throw new ConflictException("STALE_DATA", STALE);
        }
        return saveArea(area, request, id);
    }

    private AreaResponse saveArea(DeliveryArea area, AreaRequest r, Long id) {
        String district = r.district().trim();
        String town = r.town() == null || r.town().isBlank() ? null : r.town().trim();
        if (areas.existsPlace(district, town == null ? "" : town, id)) {
            throw new ConflictException("DELIVERY_AREA_EXISTS", "This district and town already has a delivery area.");
        }
        area.update(r.name().trim(), district, town, r.deliveryCharge(), r.cakeDeliveryAllowed(),
                r.extraLeadWorkingDays() == null ? 0 : r.extraLeadWorkingDays(),
                r.active() == null || r.active(), r.notes() == null || r.notes().isBlank() ? null : r.notes().trim());
        DeliveryArea saved = areas.saveAndFlush(area);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("name", saved.getName());
        details.put("district", saved.getDistrict());
        details.put("deliveryCharge", saved.getDeliveryCharge().toPlainString());
        details.put("cakeDeliveryAllowed", saved.isCakeDeliveryAllowed());
        details.put("active", saved.isActive());
        audit.record(id == null ? "DELIVERY_AREA_CREATED" : "DELIVERY_AREA_UPDATED", "DELIVERY_AREA",
                saved.getId(), details);
        return toResponse(saved);
    }

    // Public holidays and blocked dates

    @Transactional(readOnly = true)
    public List<BlockedDateResponse> listBlockedDates(LocalDate from, LocalDate to) {
        LocalDate start = from == null ? businessTime.today() : from;
        LocalDate end = to == null ? start.plusYears(1) : to;
        if (end.isBefore(start)) {
            throw new BusinessRuleException("DELIVERY_RANGE_INVALID", "The end date must not be before the start.");
        }
        return blockedDates.findByDateBetweenOrderByDateAsc(start, end).stream()
                .map(DeliverySettingsService::toResponse).toList();
    }

    @Transactional
    public BlockedDateResponse addBlockedDate(BlockedDateRequest request) {
        if (request.date().isBefore(businessTime.today())) {
            throw new BusinessRuleException("BLOCKED_DATE_IN_PAST", "Choose today or a future date.");
        }
        if (blockedDates.existsByDate(request.date())) {
            throw new ConflictException("BLOCKED_DATE_EXISTS", "This date is already blocked.");
        }
        BlockedDate saved = blockedDates.saveAndFlush(new BlockedDate(request.date(), request.type(),
                request.reason().trim(), false));
        audit.record("DELIVERY_DATE_BLOCKED", "DELIVERY_BLOCKED_DATE", saved.getId(),
                Map.of("date", saved.getDate().toString(), "type", saved.getType().name()));
        return toResponse(saved);
    }

    @Transactional
    public void deleteBlockedDate(long id) {
        BlockedDate blocked = blockedDates.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Blocked date", id));
        blockedDates.delete(blocked);
        audit.record("DELIVERY_DATE_UNBLOCKED", "DELIVERY_BLOCKED_DATE", id,
                Map.of("date", blocked.getDate().toString(), "type", blocked.getType().name()));
    }

    static AreaResponse toResponse(DeliveryArea a) {
        return new AreaResponse(a.getId(), a.getName(), a.getDistrict(), a.getTown(), a.getDeliveryCharge(), "LKR",
                a.isCakeDeliveryAllowed(), a.getExtraLeadWorkingDays(), a.isActive(), a.getNotes(), a.isDevFixture(),
                a.getVersion());
    }

    static BlockedDateResponse toResponse(BlockedDate b) {
        return new BlockedDateResponse(b.getId(), b.getDate(), b.getType(), b.getReason(), b.isDevFixture());
    }
}
