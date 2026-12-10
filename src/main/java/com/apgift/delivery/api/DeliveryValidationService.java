package com.apgift.delivery.api;

import com.apgift.catalog.api.CatalogLookupService;
import com.apgift.catalog.api.CatalogLookupService.CategorySnapshot;
import com.apgift.catalog.api.CatalogLookupService.ProductSnapshot;
import com.apgift.catalog.api.CatalogLookupService.VariantSnapshot;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.util.BusinessTime;
import com.apgift.delivery.api.DeliveryContracts.AreaView;
import com.apgift.delivery.api.DeliveryContracts.DateKind;
import com.apgift.delivery.api.DeliveryContracts.DeliveryCheck;
import com.apgift.delivery.api.DeliveryContracts.DeliveryQuote;
import com.apgift.delivery.api.DeliveryContracts.PreparationNote;
import com.apgift.delivery.area.DeliveryArea;
import com.apgift.delivery.area.DeliveryAreaRepository;
import com.apgift.delivery.calendar.BlockedDate;
import com.apgift.delivery.calendar.BlockedDateRepository;
import com.apgift.delivery.calendar.BlockedDateType;
import com.apgift.delivery.calendar.DayStatus;
import com.apgift.delivery.calendar.DeliveryCalendar;
import com.apgift.delivery.settings.DeliverySettings;
import com.apgift.delivery.settings.DeliverySettingsRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Module 8 internal delivery contract for Modules 3, 4 and 5. Backend validation is authoritative: callers must
 * validate again when the order or quotation is saved, even if the frontend already disabled unavailable dates.
 *
 * <p>Error codes (422 unless noted): DELIVERY_DATE_REQUIRED, DELIVERY_DATE_PAST, DELIVERY_DATE_ORDER_DATE,
 * DELIVERY_DATE_SUNDAY, DELIVERY_DATE_SATURDAY_CLOSED, DELIVERY_DATE_PUBLIC_HOLIDAY, DELIVERY_DATE_BLOCKED,
 * DELIVERY_DATE_LEAD_TIME, DELIVERY_DATE_BEYOND_HORIZON, DELIVERY_AREA_REQUIRED, DELIVERY_AREA_NOT_ELIGIBLE,
 * DELIVERY_DESTINATION_NOT_ELIGIBLE, DELIVERY_AREA_CAKE_RESTRICTED, DELIVERY_ITEM_NOT_FOUND.
 */
@Service
@Transactional(readOnly = true)
public class DeliveryValidationService {

    public static final String CURRENCY = "LKR";

    private final DeliverySettingsRepository settings;
    private final DeliveryAreaRepository areas;
    private final BlockedDateRepository blockedDates;
    private final CatalogLookupService catalog;
    private final BusinessTime businessTime;

    public DeliveryValidationService(DeliverySettingsRepository settings, DeliveryAreaRepository areas,
            BlockedDateRepository blockedDates, CatalogLookupService catalog, BusinessTime businessTime) {
        this.settings = settings;
        this.areas = areas;
        this.blockedDates = blockedDates;
        this.catalog = catalog;
        this.businessTime = businessTime;
    }

    /** The current calendar (today in Asia/Colombo, Saturday/Sunday/holiday settings, holidays and blocked dates). */
    public DeliveryCalendar calendar() {
        DeliverySettings current = settings.current();
        LocalDate today = businessTime.today();
        Map<LocalDate, BlockedDateType> closures = new HashMap<>();
        for (BlockedDate blocked : blockedDates.findByDateGreaterThanEqualOrderByDateAsc(today)) {
            closures.put(blocked.getDate(), blocked.getType());
        }
        return new DeliveryCalendar(today, current.isSaturdayDeliveries(), current.isSundayDeliveries(),
                current.isPublicHolidayDeliveries(), closures, current.getBookingHorizonDays());
    }

    /** Whether the owner has turned Sunday deliveries on (Module 3 bulk inquiry preferred dates). */
    public boolean sundayDeliveries() {
        return settings.current().isSundayDeliveries();
    }

    /** For Module 3 bulk inquiry dates and others: true when the date is a working delivery day (not lead time). */
    public boolean isDeliveryDay(LocalDate date) {
        return calendar().isWorkingDay(date);
    }

    /** Earliest delivery date with the configured minimum lead time (no product-specific preparation). */
    public LocalDate earliestDeliveryDate() {
        return calendar().earliestDate(settings.current().getMinLeadWorkingDays());
    }

    /** Earliest delivery date after the given number of working days (at least the configured minimum). */
    public LocalDate earliestDeliveryDate(int workingDays) {
        return calendar().earliestDate(Math.max(workingDays, settings.current().getMinLeadWorkingDays()));
    }

    public Optional<AreaView> findArea(long areaId) {
        return areas.findById(areaId).map(DeliveryValidationService::view);
    }

    /** Best active area for an address: the town-specific area first, then a district-wide one. */
    public Optional<AreaView> matchArea(String district, String town) {
        if (district == null || district.isBlank()) {
            return Optional.empty();
        }
        return areas.findActiveMatches(normalizePlace(district), town == null ? "" : normalizePlace(town)).stream()
                .findFirst().map(DeliveryValidationService::view);
    }

    /** Trims and collapses inner whitespace so "  Kurunegala  town " matches "Kurunegala town". */
    static String normalizePlace(String value) {
        return value.trim().replaceAll("\\s+", " ");
    }

    public List<AreaView> activeAreas() {
        return areas.findByActiveTrueOrderByDistrictAscNameAsc().stream().map(DeliveryValidationService::view)
                .toList();
    }

    /** Validates a customer-requested date and destination; returns the charge and snapshot data. */
    public DeliveryQuote validateRequestedDate(DeliveryCheck check) {
        return validate(check, DateKind.REQUESTED, false);
    }

    /** Validates an owner-confirmed date: same destination rules, closures apply, customer lead time does not. */
    public DeliveryQuote validateConfirmedDate(DeliveryCheck check) {
        return validate(check, DateKind.CONFIRMED, false);
    }

    /**
     * As {@link #validateConfirmedDate(DeliveryCheck)}, but when the date equals the order's already-confirmed date
     * the Saturday, Sunday and public-holiday settings are not re-applied, so changing those settings never
     * invalidates existing confirmed orders. Blocked dates, past dates, the horizon and area rules still apply.
     */
    public DeliveryQuote validateConfirmedDate(DeliveryCheck check, LocalDate alreadyConfirmedDate) {
        boolean kept = check.date() != null && check.date().equals(alreadyConfirmedDate);
        return validate(check, DateKind.CONFIRMED, kept);
    }

    private DeliveryQuote validate(DeliveryCheck check, DateKind kind, boolean keptConfirmedDate) {
        if (check.date() == null) {
            throw new BusinessRuleException("DELIVERY_DATE_REQUIRED", "Choose a delivery date.");
        }
        Requirements requirements = requirements(check.variantIds(), check.productIds(),
                check.extraPreparationDays(), false);
        AreaView area = requireDestination(check, requirements);
        int workingDays = requirements.workingDays() + area.extraLeadWorkingDays();
        DeliveryCalendar calendar = keptConfirmedDate ? calendar().withAllWeekdaysAndHolidaysOpen() : calendar();
        DayStatus status = kind == DateKind.REQUESTED ? calendar.status(check.date(), workingDays)
                : calendar.confirmedStatus(check.date());
        if (status != DayStatus.AVAILABLE) {
            throw new BusinessRuleException("DELIVERY_DATE_" + status.name(), dateMessage(status, calendar,
                    workingDays));
        }
        return new DeliveryQuote(kind, check.date(), calendar.earliestDate(workingDays), workingDays, area,
                area.deliveryCharge(), CURRENCY, requirements.notes(), requirements.nearbyOnly());
    }

    private static String dateMessage(DayStatus status, DeliveryCalendar calendar, int workingDays) {
        return switch (status) {
            case LEAD_TIME -> "This order needs at least " + workingDays
                    + " working days. The earliest delivery date is " + calendar.earliestDate(workingDays) + ".";
            case BEYOND_HORIZON -> "Delivery dates can be booked up to " + calendar.lastBookableDate() + ".";
            default -> status.label() + ". Choose another delivery date.";
        };
    }

    public AreaView requireDestination(DeliveryCheck check, Requirements requirements) {
        AreaView area;
        if (check.areaId() != null) {
            area = areas.findById(check.areaId()).filter(DeliveryArea::isActive).map(DeliveryValidationService::view)
                    .orElseThrow(() -> new BusinessRuleException("DELIVERY_AREA_NOT_ELIGIBLE",
                            "We do not deliver to the selected area. Choose another delivery area."));
        } else if (check.district() != null && !check.district().isBlank()) {
            area = matchArea(check.district(), check.town()).orElseThrow(() -> new BusinessRuleException(
                    "DELIVERY_DESTINATION_NOT_ELIGIBLE", destinationMessage(check.district(), check.town())));
        } else {
            throw new BusinessRuleException("DELIVERY_AREA_REQUIRED", "Choose a delivery area.");
        }
        if (requirements.nearbyOnly() && !area.cakeDeliveryAllowed()) {
            throw new BusinessRuleException("DELIVERY_AREA_CAKE_RESTRICTED",
                    "Customized cakes are delivered only to approved nearby areas. Choose a nearby area.");
        }
        return area;
    }

    private static String destinationMessage(String district, String town) {
        String place = town == null || town.isBlank() ? normalizePlace(district)
                : normalizePlace(town) + ", " + normalizePlace(district);
        return "Delivery is not available to " + place + " yet. Choose another delivery address or contact the shop.";
    }

    /**
     * Working days needed by the items: the larger of the configured minimum lead time, the longest product
     * preparation time and the caller's extra days. Area extra days are added by the caller.
     *
     * @param publicOnly true for the public endpoint: hidden or unsellable items are reported as not found
     */
    public Requirements requirements(List<Long> variantIds, List<Long> productIds, int extraPreparationDays,
            boolean publicOnly) {
        DeliverySettings current = settings.current();
        Set<String> nearbySlugs = Set.copyOf(current.getNearbyOnlyCategorySlugs());
        Map<Long, PreparationNote> notes = new LinkedHashMap<>();
        Map<Long, Boolean> categoryNearby = new HashMap<>();
        if (variantIds != null && !variantIds.isEmpty()) {
            Set<Long> wanted = Set.copyOf(variantIds);
            List<VariantSnapshot> found = catalog.findVariants(wanted);
            if (found.size() != wanted.size() || (publicOnly && found.stream().anyMatch(v -> !v.sellable()))) {
                throw itemNotFound();
            }
            for (VariantSnapshot v : found) {
                boolean nearby = nearby(v.categoryId(), nearbySlugs, categoryNearby);
                notes.merge(v.productId(), new PreparationNote(v.productId(), v.productName(), v.preparationDays(),
                        nearby), (a, b) -> a);
            }
        }
        if (productIds != null) {
            for (Long productId : Set.copyOf(productIds)) {
                ProductSnapshot product = catalog.findProduct(productId)
                        .filter(p -> !publicOnly || p.publiclyVisible()).orElseThrow(this::itemNotFound);
                boolean nearby = nearby(product.categoryId(), nearbySlugs, categoryNearby);
                notes.merge(product.productId(), new PreparationNote(product.productId(), product.name(),
                        product.preparationDays(), nearby), (a, b) -> a);
            }
        }
        int longest = notes.values().stream().mapToInt(PreparationNote::preparationDays).max().orElse(0);
        int workingDays = Math.max(current.getMinLeadWorkingDays(), Math.max(longest, extraPreparationDays));
        boolean nearbyOnly = notes.values().stream().anyMatch(PreparationNote::nearbyOnly);
        List<PreparationNote> relevant = new ArrayList<>(notes.values().stream()
                .filter(n -> n.nearbyOnly() || n.preparationDays() > current.getMinLeadWorkingDays())
                .collect(Collectors.toList()));
        return new Requirements(workingDays, current.getMinLeadWorkingDays(), relevant, nearbyOnly);
    }

    private boolean nearby(Long categoryId, Set<String> nearbySlugs, Map<Long, Boolean> cache) {
        if (categoryId == null || nearbySlugs.isEmpty()) {
            return false;
        }
        return cache.computeIfAbsent(categoryId, id -> catalog.findCategory(id).map(CategorySnapshot::slug)
                .map(nearbySlugs::contains).orElse(false));
    }

    private BusinessRuleException itemNotFound() {
        return new BusinessRuleException("DELIVERY_ITEM_NOT_FOUND", "One of the products is no longer available.");
    }

    static AreaView view(DeliveryArea a) {
        return new AreaView(a.getId(), a.getName(), a.getDistrict(), a.getTown(), a.getDeliveryCharge(), CURRENCY,
                a.isCakeDeliveryAllowed(), a.getExtraLeadWorkingDays(), a.isActive(), a.isDevFixture());
    }

    /** Lead-time needs of a set of items. */
    public record Requirements(int workingDays, int minimumLeadWorkingDays, List<PreparationNote> notes,
            boolean nearbyOnly) {
    }
}
