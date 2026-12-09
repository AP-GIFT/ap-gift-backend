package com.apgift.accounts.verification;

import com.apgift.accounts.auth.dto.UserResponse;
import com.apgift.accounts.messaging.SmsSender;
import com.apgift.accounts.security.AuthRateLimitProperties;
import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.ratelimit.RateLimitExceededException;
import com.apgift.common.util.SecureTokens;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.crypto.SecretKey;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Six-digit phone verification codes: cryptographically random, stored as an HMAC, valid
 * for 10 minutes, at most 5 wrong attempts, resend cool-down and hourly/daily send limits.
 * Delivery goes through {@link SmsSender}; without a provider the feature reports itself
 * unavailable instead of pretending to verify the number.
 */
@Service
public class PhoneVerificationService {

    public static final int CODE_LENGTH = 6;
    static final Duration CODE_LIFETIME = Duration.ofMinutes(10);
    static final int MAX_ATTEMPTS = 5;

    private final PhoneVerificationChallengeRepository challenges;
    private final UserRepository users;
    private final SmsSender smsSender;
    private final AuthRateLimitProperties limits;
    private final AuditLogService auditLog;
    private final Clock clock;
    private final byte[] hmacKey;

    public PhoneVerificationService(PhoneVerificationChallengeRepository challenges, UserRepository users,
            SmsSender smsSender, AuthRateLimitProperties limits, AuditLogService auditLog, Clock clock,
            SecretKey jwtSigningKey) {
        this.challenges = challenges;
        this.users = users;
        this.smsSender = smsSender;
        this.limits = limits;
        this.auditLog = auditLog;
        this.clock = clock;
        // Separate key derived from the server secret, so codes cannot be brute-forced from a database copy.
        this.hmacKey = SecureTokens.hmacSha256Hex(jwtSigningKey.getEncoded(), "ap-gift:phone-verification:v1")
                .getBytes(StandardCharsets.UTF_8);
    }

    /** Sends a new code to the user's current phone number. */
    @Transactional(noRollbackFor = RateLimitExceededException.class)
    public VerificationStatusResponse send(long userId) {
        User user = activeUser(userId);
        if (user.isPhoneVerified()) {
            throw new ConflictException("PHONE_ALREADY_VERIFIED", "Your phone number is already verified.");
        }
        if (!smsSender.available()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SMS_PROVIDER_NOT_CONFIGURED",
                    "Phone verification is not available yet. Please contact the shop.");
        }
        Instant now = Instant.now(clock);
        Optional<PhoneVerificationChallenge> last = challenges.findFirstByUserIdOrderByCreatedAtDesc(userId);
        if (last.isPresent()) {
            Instant nextAllowed = last.get().getCreatedAt().plus(limits.verificationResendCooldown());
            if (now.isBefore(nextAllowed)) {
                throw new RateLimitExceededException("VERIFICATION_RESEND_TOO_SOON",
                        "Please wait before requesting another code.", Duration.between(now, nextAllowed)
                                .toSeconds() + 1);
            }
        }
        if (challenges.countByUserIdAndCreatedAtAfter(userId, now.minus(Duration.ofHours(1)))
                >= limits.verificationSendsPerHour()
                || challenges.countByPhoneAndCreatedAtAfter(user.getPhone(), now.minus(Duration.ofDays(1)))
                        >= limits.verificationSendsPerPhonePerDay()) {
            throw new RateLimitExceededException("TOO_MANY_VERIFICATION_CODES",
                    "Too many codes were requested. Please try again later.", 3600);
        }

        challenges.findOpenForUpdate(userId).forEach(c -> c.invalidate(now));
        PhoneVerificationChallenge challenge = challenges.save(new PhoneVerificationChallenge(userId,
                user.getPhone(), now, now.plus(CODE_LIFETIME), MAX_ATTEMPTS));
        String code = SecureTokens.numericCode(CODE_LENGTH);
        challenge.setCodeHash(hash(challenge, code));
        smsSender.send(user.getPhone(), "Your AP Gift verification code is " + code
                + ". It expires in 10 minutes. Do not share it.");
        auditLog.record("PHONE_VERIFICATION_SENT", "user", userId, Map.of("channel", smsSender.channel().name()));
        return status(challenge, now);
    }

    /** Checks a code. Wrong codes count towards the attempt limit even though the request fails. */
    @Transactional(noRollbackFor = ApiException.class)
    public UserResponse confirm(long userId, String code) {
        User user = activeUser(userId);
        if (user.isPhoneVerified()) {
            return UserResponse.from(user);
        }
        Instant now = Instant.now(clock);
        List<PhoneVerificationChallenge> open = challenges.findOpenForUpdate(userId);
        if (open.isEmpty()) {
            throw new BusinessRuleException("VERIFICATION_NOT_FOUND", "Request a new verification code.");
        }
        PhoneVerificationChallenge challenge = open.getFirst();
        if (challenge.isExpired(now)) {
            challenge.invalidate(now);
            throw new BusinessRuleException("VERIFICATION_EXPIRED", "This code has expired. Request a new one.");
        }
        if (challenge.isLocked()) {
            challenge.invalidate(now);
            throw new RateLimitExceededException("VERIFICATION_LOCKED",
                    "Too many wrong codes. Request a new code.", 1);
        }
        if (!challenge.getPhone().equals(user.getPhone())) {
            challenge.invalidate(now);
            throw new BusinessRuleException("VERIFICATION_NOT_FOUND", "Request a new verification code.");
        }
        String normalized = code == null ? "" : code.replaceAll("\\s", "");
        if (!SecureTokens.constantTimeEquals(hash(challenge, normalized), challenge.getCodeHash())) {
            challenge.recordFailedAttempt();
            int remaining = challenge.getMaxAttempts() - challenge.getAttempts();
            if (remaining <= 0) {
                challenge.invalidate(now);
                throw new RateLimitExceededException("VERIFICATION_LOCKED",
                        "Too many wrong codes. Request a new code.", 1);
            }
            throw new BusinessRuleException("VERIFICATION_CODE_INVALID",
                    "The code is incorrect. " + remaining + (remaining == 1 ? " attempt" : " attempts") + " left.");
        }
        challenge.consume(now);
        user.markPhoneVerified();
        auditLog.record("PHONE_VERIFIED", "user", userId, null);
        return UserResponse.from(user);
    }

    /** Current state for the verification screen. */
    @Transactional(readOnly = true)
    public VerificationStatusResponse status(long userId) {
        User user = activeUser(userId);
        Instant now = Instant.now(clock);
        Optional<PhoneVerificationChallenge> last = challenges.findFirstByUserIdOrderByCreatedAtDesc(userId);
        if (user.isPhoneVerified() || last.isEmpty()) {
            return new VerificationStatusResponse(user.isPhoneVerified(), mask(user.getPhone()), null,
                    last.map(c -> c.getCreatedAt().plus(limits.verificationResendCooldown())).orElse(null),
                    0, smsSender.channel().name());
        }
        return status(last.get(), now).withVerified(false);
    }

    private VerificationStatusResponse status(PhoneVerificationChallenge c, Instant now) {
        boolean usable = c.isOpen() && !c.isExpired(now) && !c.isLocked();
        return new VerificationStatusResponse(false, mask(c.getPhone()), usable ? c.getExpiresAt() : null,
                c.getCreatedAt().plus(limits.verificationResendCooldown()),
                usable ? c.getMaxAttempts() - c.getAttempts() : 0, smsSender.channel().name());
    }

    private String hash(PhoneVerificationChallenge challenge, String code) {
        return SecureTokens.hmacSha256Hex(hmacKey, challenge.getId() + ":" + challenge.getPhone() + ":" + code);
    }

    private User activeUser(long userId) {
        return users.findById(userId).filter(User::isActive)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                        "Authentication is required."));
    }

    /** +94 7X XXX XX42 style mask. */
    static String mask(String phone) {
        if (phone == null || phone.length() < 6) {
            return "";
        }
        return "+94 " + phone.charAt(3) + "X XXX XX" + phone.substring(phone.length() - 2);
    }

    /**
     * @param verified          true once the number is verified
     * @param maskedPhone       number the code goes to, partly hidden
     * @param expiresAt         when the current code stops working, or null when no code is usable
     * @param resendAvailableAt earliest time for a new code
     * @param attemptsRemaining wrong codes still allowed for the current code
     * @param deliveryChannel   NONE, DEV_LOG (development: written to the server log only) or SMS
     */
    public record VerificationStatusResponse(boolean verified, String maskedPhone, Instant expiresAt,
            Instant resendAvailableAt, int attemptsRemaining, String deliveryChannel) {

        VerificationStatusResponse withVerified(boolean value) {
            return new VerificationStatusResponse(value, maskedPhone, expiresAt, resendAvailableAt, attemptsRemaining,
                    deliveryChannel);
        }
    }
}
