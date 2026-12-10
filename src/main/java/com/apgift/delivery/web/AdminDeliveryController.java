package com.apgift.delivery.web;

import com.apgift.common.web.ApiPaths;
import com.apgift.delivery.courier.CourierService;
import com.apgift.delivery.courier.CourierService.CourierRequest;
import com.apgift.delivery.courier.CourierService.CourierView;
import com.apgift.delivery.record.DeliveryDtos.CostRequest;
import com.apgift.delivery.record.DeliveryDtos.CourierAssignmentRequest;
import com.apgift.delivery.record.DeliveryDtos.CreateDeliveryRequest;
import com.apgift.delivery.record.DeliveryDtos.DeliveryDetail;
import com.apgift.delivery.record.DeliveryDtos.DeliveryList;
import com.apgift.delivery.record.DeliveryDtos.ScheduleRequest;
import com.apgift.delivery.record.DeliveryDtos.StatusRequest;
import com.apgift.delivery.record.DeliveryDtos.UpdateRequest;
import com.apgift.delivery.record.DeliveryService;
import com.apgift.finance.api.OwnerGuard;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** A11 Delivery Management and courier services. Owner only (route rule plus OwnerGuard). */
@RestController
@Tag(name = "Delivery management (Module 8)")
public class AdminDeliveryController {

    private static final String BASE = ApiPaths.ADMIN + "/deliveries";

    private final DeliveryService deliveries;
    private final CourierService couriers;

    public AdminDeliveryController(DeliveryService deliveries, CourierService couriers) {
        this.deliveries = deliveries;
        this.couriers = couriers;
    }

    @GetMapping(BASE)
    public DeliveryList list(@RequestParam(required = false) String q, @RequestParam(required = false) String status,
            @RequestParam(required = false) Long courierId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        OwnerGuard.requireOwner();
        return deliveries.list(new DeliveryService.Filter(q, status, courierId, from, to));
    }

    @PostMapping(BASE)
    public ResponseEntity<DeliveryDetail> create(@Valid @RequestBody CreateDeliveryRequest request) {
        OwnerGuard.requireOwner();
        return ResponseEntity.status(HttpStatus.CREATED).body(deliveries.create(request.orderReference()));
    }

    @GetMapping(BASE + "/{reference}")
    public DeliveryDetail detail(@PathVariable String reference) {
        OwnerGuard.requireOwner();
        return deliveries.detail(reference);
    }

    @PutMapping(BASE + "/{reference}/schedule")
    public DeliveryDetail schedule(@PathVariable String reference, @Valid @RequestBody ScheduleRequest request) {
        OwnerGuard.requireOwner();
        return deliveries.schedule(reference, request);
    }

    @PutMapping(BASE + "/{reference}/courier")
    public DeliveryDetail courier(@PathVariable String reference,
            @Valid @RequestBody CourierAssignmentRequest request) {
        OwnerGuard.requireOwner();
        return deliveries.assignCourier(reference, request);
    }

    @PostMapping(BASE + "/{reference}/status")
    public DeliveryDetail status(@PathVariable String reference, @Valid @RequestBody StatusRequest request) {
        OwnerGuard.requireOwner();
        return deliveries.changeStatus(reference, request);
    }

    @PostMapping(BASE + "/{reference}/updates")
    public DeliveryDetail update(@PathVariable String reference, @Valid @RequestBody UpdateRequest request) {
        OwnerGuard.requireOwner();
        return deliveries.addUpdate(reference, request);
    }

    @PutMapping(BASE + "/{reference}/courier-cost")
    public DeliveryDetail cost(@PathVariable String reference, @Valid @RequestBody CostRequest request) {
        OwnerGuard.requireOwner();
        return deliveries.recordCost(reference, request);
    }

    @GetMapping(ApiPaths.ADMIN + "/couriers")
    public List<CourierView> couriers() {
        OwnerGuard.requireOwner();
        return couriers.list();
    }

    @PostMapping(ApiPaths.ADMIN + "/couriers")
    public ResponseEntity<CourierView> createCourier(@Valid @RequestBody CourierRequest request) {
        OwnerGuard.requireOwner();
        return ResponseEntity.status(HttpStatus.CREATED).body(couriers.create(request));
    }

    @PutMapping(ApiPaths.ADMIN + "/couriers/{id}")
    public CourierView updateCourier(@PathVariable long id, @Valid @RequestBody CourierRequest request) {
        OwnerGuard.requireOwner();
        return couriers.update(id, request);
    }
}
