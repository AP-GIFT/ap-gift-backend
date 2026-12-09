package com.apgift.common.health;

import com.apgift.common.util.BusinessTime;
import com.apgift.common.web.ApiPaths;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.OffsetDateTime;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public liveness check used by the frontend setup page and future hosting checks. */
@RestController
@RequestMapping(ApiPaths.V1 + "/health")
@Tag(name = "Health")
public class HealthController {

    private final BusinessTime businessTime;

    public HealthController(BusinessTime businessTime) {
        this.businessTime = businessTime;
    }

    @GetMapping
    @Operation(summary = "Check that the API is running")
    public HealthResponse health() {
        return new HealthResponse("UP", "ap-gift-backend", businessTime.nowInBusinessZone().toOffsetDateTime());
    }

    public record HealthResponse(String status, String service, OffsetDateTime time) {
    }
}
