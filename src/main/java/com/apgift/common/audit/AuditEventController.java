package com.apgift.common.audit;

import com.apgift.common.response.PageResponse;
import com.apgift.common.web.ApiPaths;
import java.time.Instant;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Owner-only read access to the audit log (newest first). */
@RestController
public class AuditEventController {

    private final AuditEventRepository events;

    public AuditEventController(AuditEventRepository events) {
        this.events = events;
    }

    @GetMapping(ApiPaths.ADMIN + "/audit-events")
    public PageResponse<AuditEventResponse> list(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size, @RequestParam(required = false) String action) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
        var result = action == null || action.isBlank()
                ? events.findAllByOrderByOccurredAtDescIdDesc(pageable)
                : events.findByActionOrderByOccurredAtDescIdDesc(action.trim(), pageable);
        return PageResponse.from(result, AuditEventResponse::from);
    }

    public record AuditEventResponse(Long id, Instant occurredAt, Long actorUserId, String actorRole, String action,
            String targetType, String targetId, String ipAddress, String details) {

        static AuditEventResponse from(AuditEvent e) {
            return new AuditEventResponse(e.getId(), e.getOccurredAt(), e.getActorUserId(), e.getActorRole(),
                    e.getAction(), e.getTargetType(), e.getTargetId(), e.getIpAddress(), e.getDetails());
        }
    }
}
