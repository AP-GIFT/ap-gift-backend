package com.apgift.accounts.profile;

import com.apgift.accounts.auth.dto.UserResponse;
import com.apgift.accounts.security.CurrentUser;
import com.apgift.accounts.session.AuthSession;
import com.apgift.accounts.session.AuthSessionService;
import com.apgift.common.web.ApiPaths;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Own account: profile and signed-in sessions. Always identified by the verified token. */
@RestController
public class ProfileController {

    private final ProfileService profiles;
    private final AuthSessionService sessions;
    private final CurrentUser currentUser;

    public ProfileController(ProfileService profiles, AuthSessionService sessions, CurrentUser currentUser) {
        this.profiles = profiles;
        this.sessions = sessions;
        this.currentUser = currentUser;
    }

    @GetMapping(ApiPaths.V1 + "/me")
    public UserResponse me() {
        return profiles.get(currentUser.id());
    }

    @GetMapping(ApiPaths.V1 + "/me/summary")
    public AccountSummaryResponse summary() {
        return profiles.summary(currentUser.id());
    }

    @PatchMapping(ApiPaths.V1 + "/me")
    public UserResponse update(@Valid @RequestBody UpdateProfileRequest request) {
        return profiles.update(currentUser.id(), request);
    }

    @GetMapping(ApiPaths.V1 + "/me/sessions")
    public List<SessionResponse> sessions() {
        UUID current = currentUser.sessionId();
        return sessions.activeSessions(currentUser.id()).stream()
                .map(s -> SessionResponse.from(s, s.getPublicId().equals(current)))
                .toList();
    }

    @DeleteMapping(ApiPaths.V1 + "/me/sessions/{sessionId}")
    public ResponseEntity<Void> revoke(@PathVariable UUID sessionId) {
        sessions.revokeOwn(currentUser.id(), sessionId);
        return ResponseEntity.noContent().build();
    }

    /** Signs out every other browser or device; this one stays signed in. */
    @PostMapping(ApiPaths.V1 + "/me/sessions/revoke-others")
    public Map<String, Integer> revokeOthers() {
        int count = sessions.revokeOthersForUser(currentUser.id(), currentUser.sessionId(),
                AuthSessionService.REASON_REVOKED_BY_USER);
        return Map.of("revoked", count);
    }

    public record SessionResponse(UUID id, Instant createdAt, Instant lastUsedAt, Instant expiresAt,
            String userAgent, String ipAddress, boolean current) {

        static SessionResponse from(AuthSession s, boolean current) {
            Instant expires = s.getIdleExpiresAt().isBefore(s.getAbsoluteExpiresAt()) ? s.getIdleExpiresAt()
                    : s.getAbsoluteExpiresAt();
            return new SessionResponse(s.getPublicId(), s.getCreatedAt(), s.getLastUsedAt(), expires,
                    s.getUserAgent(), s.getIpAddress(), current);
        }
    }
}
