package com.apgift.delivery.web;

import com.apgift.common.web.ApiPaths;
import com.apgift.delivery.settings.DeliverySettingsService;
import com.apgift.delivery.web.DeliveryDtos.AreaRequest;
import com.apgift.delivery.web.DeliveryDtos.AreaResponse;
import com.apgift.delivery.web.DeliveryDtos.BlockedDateRequest;
import com.apgift.delivery.web.DeliveryDtos.BlockedDateResponse;
import com.apgift.delivery.web.DeliveryDtos.DeliverySettingsPatch;
import com.apgift.delivery.web.DeliveryDtos.DeliverySettingsResponse;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Owner delivery settings (A14 Delivery Settings tab). Owner role is enforced for /admin/** by SecurityConfig. */
@RestController
public class DeliverySettingsController {

    private static final String SETTINGS = ApiPaths.ADMIN + "/settings";

    private final DeliverySettingsService service;

    public DeliverySettingsController(DeliverySettingsService service) {
        this.service = service;
    }

    @GetMapping(SETTINGS + "/delivery")
    public DeliverySettingsResponse get() {
        return service.get();
    }

    @PatchMapping(SETTINGS + "/delivery")
    public DeliverySettingsResponse update(@Valid @RequestBody DeliverySettingsPatch patch) {
        return service.update(patch);
    }

    @GetMapping(SETTINGS + "/delivery/areas")
    public List<AreaResponse> areas() {
        return service.listAreas();
    }

    @PostMapping(SETTINGS + "/delivery/areas")
    public ResponseEntity<AreaResponse> createArea(@Valid @RequestBody AreaRequest request) {
        AreaResponse created = service.createArea(request);
        return ResponseEntity.created(URI.create(SETTINGS + "/delivery/areas/" + created.id())).body(created);
    }

    @PutMapping(SETTINGS + "/delivery/areas/{id}")
    public AreaResponse updateArea(@PathVariable long id, @Valid @RequestBody AreaRequest request) {
        return service.updateArea(id, request);
    }

    @GetMapping(SETTINGS + "/blocked-dates")
    public List<BlockedDateResponse> blockedDates(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.listBlockedDates(from, to);
    }

    @PostMapping(SETTINGS + "/blocked-dates")
    public ResponseEntity<BlockedDateResponse> addBlockedDate(@Valid @RequestBody BlockedDateRequest request) {
        BlockedDateResponse created = service.addBlockedDate(request);
        return ResponseEntity.created(URI.create(SETTINGS + "/blocked-dates/" + created.id())).body(created);
    }

    @DeleteMapping(SETTINGS + "/blocked-dates/{id}")
    public ResponseEntity<Void> deleteBlockedDate(@PathVariable long id) {
        service.deleteBlockedDate(id);
        return ResponseEntity.noContent().build();
    }
}
