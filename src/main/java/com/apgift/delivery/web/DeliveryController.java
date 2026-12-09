package com.apgift.delivery.web;

import com.apgift.common.web.ApiPaths;
import com.apgift.delivery.api.DeliveryContracts.AreaView;
import com.apgift.delivery.api.DeliveryValidationService;
import com.apgift.delivery.web.DeliveryDtos.AvailabilityResponse;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Public delivery calendar (Figma C07) and approved delivery areas. Read-only; guests may call them. */
@RestController
public class DeliveryController {

    private final DeliveryAvailabilityService availability;
    private final DeliveryValidationService validation;

    public DeliveryController(DeliveryAvailabilityService availability, DeliveryValidationService validation) {
        this.availability = availability;
        this.validation = validation;
    }

    /**
     * Delivery date availability. Optional: {@code areaId} (or {@code district} + {@code town}) for destination
     * eligibility and charge, repeated {@code variantId}/{@code productId} for preparation time and cake
     * restrictions, {@code from}/{@code to} (default: 42 days from today, at most 93).
     */
    @GetMapping(ApiPaths.V1 + "/delivery/availability")
    public AvailabilityResponse availability(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long areaId,
            @RequestParam(required = false) String district,
            @RequestParam(required = false) String town,
            @RequestParam(name = "variantId", required = false) List<Long> variantIds,
            @RequestParam(name = "productId", required = false) List<Long> productIds,
            @RequestParam(defaultValue = "0") int extraPreparationDays) {
        return availability.availability(from, to, areaId, district, town, variantIds, productIds,
                extraPreparationDays);
    }

    /** Active owner-approved delivery areas with their configured charges. */
    @GetMapping(ApiPaths.V1 + "/delivery/areas")
    public List<AreaView> areas() {
        return validation.activeAreas();
    }
}
