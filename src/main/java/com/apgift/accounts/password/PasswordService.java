package com.apgift.accounts.password;

import com.apgift.accounts.messaging.EmailSender;
import com.apgift.accounts.messaging.MessageDeliveryException;
import com.apgift.accounts.messaging.MessagingProperties;
import com.apgift.accounts.security.AuthRateLimitProperties;
import com.apgift.accounts.security.PasswordPolicy;
import com.apgift.accounts.session.AuthSessionService;
import com.apgift.accounts.user.ContactNormalizer;
import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.common.audit.AuditLogService;
import com.apgift.common.audit.AuditLogService.AuditEntry;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.ratelimit.RateLimiter;
import com.apgift.common.util.SecureTokens;
import com.apgift.common.web.ClientInfo;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Password change (signed in) and password recovery (forgot / reset).
 *
 * <p>Recovery: a 256-bit random token is emailed as a link, stored only as a SHA-256 hash,
 * valid for 30 minutes and usable once. The forgot-password answer is identical whether or
 * not the account exists. A successful reset signs out every session of the account.
 */
@Service
public class PasswordService {

    private static final Logger log = LoggerFactory.getLogger(PasswordService.class);
    static final Duration RESET_TOKEN_LIFETIME = Duration.ofMinutes(30);
    private static final String FORGOT_IP = "forgot-ip";
    private static final String FORGOT_ACCOUNT = "forgot-account";
    private static final String RESET_IP = "reset-ip";
    private static final String CHANGE_FAILURES = "password-change-failure";

    private final UserRepository users;
    private final PasswordResetTokenRepository resetTokens;
    private final PasswordEncoder passwordEncoder;
    private final AuthSessionService sessions;
    private final EmailSender emailSender;
    private final MessagingProperties messaging;
    private final RateLimiter rateLimiter;
    private final AuthRateLimitProperties limits;
    private final AuditLogService auditLog;
    private final Clock clock;

    public PasswordService(UserRepository users, PasswordResetTokenRepository resetTokens,
            PasswordEncoder passwordEncoder, AuthSessionService sessions, EmailSender emailSender,
            MessagingProperties messaging, RateLimiter rateLimiter, AuthRateLimitProperties limits,
            AuditLogService auditLog, Clock clock) {
        this.users = users;
        this.resetTokens = resetTokens;
        this.passwordEncoder = passwordEncoder;
        this.sessions = sessions;
        this.emailSender = emailSender;
        this.messaging = messaging;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    /** Signed-in change. Other sessions are signed out; the current one stays. */
    @Transactional
    public void change(long userId, UUID currentSessionId, String currentPassword, String newPassword) {
        String key = "user:" + userId;
        rateLimiter.check(CHANGE_FAILURES, key, limits.passwordChangeFailures(), limits.passwordChangeWindow(),
                "TOO_MANY_ATTEMPTS", "Too many wrong passwords. Please wait and try again.");
        User user = users.findById(userId).filter(User::isActive)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                        "Authentication is required."));
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            rateLimiter.record(CHANGE_FAILURES, key);
            throw new BusinessRuleException("CURRENT_PASSWORD_INCORRECT", "Your current password is incorrect.");
        }
        requireNewPassword(user, newPassword);
        rateLimiter.reset(CHANGE_FAILURES, key);
        user.changePasswordHash(passwordEncoder.encode(newPassword));
        resetTokens.invalidateAllForUser(userId, Instant.now(clock));
        int revoked = sessions.revokeOthersForUser(userId, currentSessionId,
                AuthSessionService.REASON_PASSWORD_CHANGED);
        auditLog.record("PASSWORD_CHANGED", "user", userId, Map.of("otherSessionsSignedOut", revoked));
    }

    /**
     * Starts recovery. Always returns normally for unknown accounts (no account enumeration).
     * Fails with 503 only when no email provider is configured at all.
     */
    @Transactional
    public void forgot(String identifier, ClientInfo client) {
        rateLimiter.consume(FORGOT_IP, client.ipAddress(), limits.forgotPasswordPerIp(),
                limits.forgotPasswordWindow(), "TOO_MANY_REQUESTS",
                "Too many recovery requests. Please try again later.");
        if (!emailSender.available()) {
            throw new MessageDeliveryException("EMAIL_PROVIDER_NOT_CONFIGURED",
                    "Password recovery by email is not available yet. Please contact the shop.");
        }
        Optional<User> found = findUser(identifier).filter(User::isActive);
        if (found.isEmpty()) {
            auditLog.record(new AuditEntry("PASSWORD_RESET_REQUESTED_UNKNOWN", null, null, null, null,
                    client.ipAddress(), null));
            return;
        }
        User user = found.get();
        if (rateLimiter.tryConsume(FORGOT_ACCOUNT, "user:" + user.getId(), limits.forgotPasswordPerAccount(),
                limits.forgotPasswordWindow()) > 0) {
            return; // silently ignore extra requests for the same account
        }
        Instant now = Instant.now(clock);
        String raw = SecureTokens.urlToken(32);
        resetTokens.invalidateAllForUser(user.getId(), now);
        resetTokens.save(new PasswordResetToken(user.getId(), SecureTokens.sha256Hex(raw), now,
                now.plus(RESET_TOKEN_LIFETIME), client.ipAddress()));
        // The token travels in the URL fragment, which browsers never send to servers or in Referer headers.
        String link = messaging.frontendBaseUrl() + "/reset-password#token=" + raw;
        try {
            emailSender.send(user.getEmail(), "Reset your AP Gift password",
                    "Hello " + user.getFullName() + ",\n\nUse this link within 30 minutes to choose a new password:\n"
                            + link + "\n\nIf you did not ask for this, ignore this email; your password stays the same.");
        } catch (RuntimeException ex) {
            log.error("Password reset email could not be sent for user {}", user.getId());
            throw new MessageDeliveryException("EMAIL_DELIVERY_FAILED",
                    "We could not send the email right now. Please try again later.");
        }
        auditLog.record(new AuditEntry("PASSWORD_RESET_REQUESTED", user.getId(), user.getRole().name(), "user",
                user.getId(), client.ipAddress(), Map.of("channel", emailSender.channel().name())));
    }

    /** Completes recovery with the emailed token. Signs out every session of the account. */
    @Transactional
    public void reset(String rawToken, String newPassword, ClientInfo client) {
        rateLimiter.consume(RESET_IP, client.ipAddress(), limits.resetPasswordPerIp(), limits.resetPasswordWindow(),
                "TOO_MANY_REQUESTS", "Too many attempts. Please try again later.");
        Instant now = Instant.now(clock);
        PasswordResetToken token = (rawToken == null || rawToken.isBlank() || rawToken.length() > 200)
                ? null
                : resetTokens.findByTokenHash(SecureTokens.sha256Hex(rawToken.trim())).orElse(null);
        if (token == null || !token.isUsable(now)) {
            throw new BusinessRuleException("RESET_TOKEN_INVALID",
                    "This reset link is invalid or has expired. Request a new one.");
        }
        User user = users.findById(token.getUserId()).filter(User::isActive)
                .orElseThrow(() -> new BusinessRuleException("RESET_TOKEN_INVALID",
                        "This reset link is invalid or has expired. Request a new one."));
        requireNewPassword(user, newPassword);
        token.markUsed(now);
        user.changePasswordHash(passwordEncoder.encode(newPassword));
        resetTokens.invalidateAllForUser(user.getId(), now);
        int revoked = sessions.revokeAllForUser(user.getId(), AuthSessionService.REASON_PASSWORD_RESET);
        auditLog.record(new AuditEntry("PASSWORD_RESET_COMPLETED", user.getId(), user.getRole().name(), "user",
                user.getId(), client.ipAddress(), Map.of("sessionsSignedOut", revoked)));
    }

    private void requireNewPassword(User user, String newPassword) {
        String problem = PasswordPolicy.check(newPassword);
        if (problem != null) {
            throw new BusinessRuleException("PASSWORD_TOO_WEAK", "The new " + problem + ".");
        }
        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new BusinessRuleException("PASSWORD_UNCHANGED",
                    "The new password must be different from the current one.");
        }
    }

    private Optional<User> findUser(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            return Optional.empty();
        }
        if (identifier.contains("@")) {
            return users.findByEmail(ContactNormalizer.email(identifier));
        }
        String phone = ContactNormalizer.phone(identifier);
        return phone == null ? Optional.empty() : users.findByPhone(phone);
    }
}
