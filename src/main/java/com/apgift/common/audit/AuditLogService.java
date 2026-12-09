package com.apgift.common.audit;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Shared audit utility for every module. Records who did what to which record, for
 * security and administration events (sign-in, password changes, settings, backups,
 * status changes). Never put passwords, tokens, codes or full personal data in details.
 *
 * <pre>
 * auditLog.record("POLICY_UPDATED", "store_policy", policy.getId(), Map.of("slug", slug));
 * </pre>
 */
@Service
public class AuditLogService {

    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);

    private final AuditEventRepository events;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public AuditLogService(AuditEventRepository events, JsonMapper jsonMapper, Clock clock) {
        this.events = events;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    /** Records an event for the signed-in user, inside the caller's transaction. */
    @Transactional(propagation = Propagation.REQUIRED)
    public void record(String action, String targetType, Object targetId, Map<String, ?> details) {
        Actor actor = currentActor();
        save(new AuditEntry(action, actor.userId(), actor.role(), targetType, targetId, null, details));
    }

    /** Records an event inside the caller's transaction, with explicit actor and IP. */
    @Transactional(propagation = Propagation.REQUIRED)
    public void record(AuditEntry entry) {
        save(entry);
    }

    /**
     * Records an event in its own transaction, so it is kept even when the caller's
     * transaction rolls back (for example a failed sign-in that ends in an error response).
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordIndependently(AuditEntry entry) {
        save(entry);
    }

    private void save(AuditEntry entry) {
        String json = null;
        if (entry.details() != null && !entry.details().isEmpty()) {
            try {
                json = jsonMapper.writeValueAsString(entry.details());
            } catch (RuntimeException ex) {
                log.warn("Could not serialize audit details for {}", entry.action());
            }
        }
        events.save(new AuditEvent(Instant.now(clock), entry.actorUserId(), entry.actorRole(), entry.action(),
                entry.targetType(), entry.targetId() == null ? null : String.valueOf(entry.targetId()),
                entry.ipAddress(), json));
    }

    /** The signed-in user taken from the verified access token, or an anonymous actor. */
    public static Actor currentActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwt) {
            Long id = null;
            try {
                id = Long.parseLong(jwt.getToken().getSubject());
            } catch (NumberFormatException ignored) {
                // anonymous
            }
            Object role = jwt.getToken().getClaims().get("role");
            return new Actor(id, role == null ? null : role.toString());
        }
        return new Actor(null, null);
    }

    public record Actor(Long userId, String role) {
    }

    /** Values of one audit event. {@code targetId} may be a number, UUID or reference. */
    public record AuditEntry(String action, Long actorUserId, String actorRole, String targetType,
            Object targetId, String ipAddress, Map<String, ?> details) {
    }
}
