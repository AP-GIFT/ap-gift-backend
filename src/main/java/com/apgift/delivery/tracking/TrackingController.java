package com.apgift.delivery.tracking;

import com.apgift.common.web.ApiPaths;
import com.apgift.common.web.ClientInfo;
import com.apgift.delivery.tracking.TrackingDtos.AccessResponse;
import com.apgift.delivery.tracking.TrackingDtos.ConfirmRequest;
import com.apgift.delivery.tracking.TrackingDtos.LookupRequest;
import com.apgift.delivery.tracking.TrackingDtos.LookupResponse;
import com.apgift.delivery.tracking.TrackingDtos.TrackingView;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** Public order tracking (C11). Guests verify the phone number on the order; tracking data needs a token. */
@RestController
@Tag(name = "Order tracking (Module 8)")
public class TrackingController {

    public static final String TOKEN_HEADER = "X-Tracking-Token";

    private final TrackingService tracking;

    public TrackingController(TrackingService tracking) {
        this.tracking = tracking;
    }

    @PostMapping(ApiPaths.V1 + "/tracking/verify")
    public ResponseEntity<LookupResponse> verify(@Valid @RequestBody LookupRequest request,
            HttpServletRequest http) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).cacheControl(CacheControl.noStore())
                .body(tracking.lookup(request.orderReference(), request.phone(), ClientInfo.from(http).ipAddress()));
    }

    @PostMapping(ApiPaths.V1 + "/tracking/verify/confirm")
    public ResponseEntity<AccessResponse> confirm(@Valid @RequestBody ConfirmRequest request,
            HttpServletRequest http) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(tracking.confirm(request.verificationId(), request.code(), ClientInfo.from(http).ipAddress()));
    }

    @GetMapping(ApiPaths.V1 + "/tracking/{reference}")
    public ResponseEntity<TrackingView> view(@PathVariable String reference,
            @RequestHeader(name = TOKEN_HEADER, required = false) String token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tracking.view(reference, token));
    }
}
