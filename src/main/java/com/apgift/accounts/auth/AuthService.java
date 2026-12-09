package com.apgift.accounts.auth;

import com.apgift.accounts.auth.dto.AuthResponse;
import com.apgift.accounts.auth.dto.LoginRequest;
import com.apgift.accounts.auth.dto.RegisterRequest;
import com.apgift.accounts.auth.dto.UserResponse;
import com.apgift.accounts.security.AuthRateLimitProperties;
import com.apgift.accounts.security.JwtService;
import com.apgift.accounts.security.JwtService.IssuedToken;
import com.apgift.accounts.session.AuthSessionService;
import com.apgift.accounts.session.AuthSessionService.StartedSession;
import com.apgift.accounts.user.ContactNormalizer;
import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.common.audit.AuditLogService;
import com.apgift.common.audit.AuditLogService.AuditEntry;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.ratelimit.RateLimiter;
import com.apgift.common.web.ClientInfo;

import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** One authentication service for customers and the owner. */
@Service
public class AuthService {

    static final String LOGIN_IP_BUCKET = "login-ip";
    static final String LOGIN_FAILURE_BUCKET = "login-failure";
    private static final String REGISTER_IP_BUCKET = "register-ip";
    private static final String REFRESH_IP_BUCKET = "refresh-ip";

    /** Compared against when the account is unknown, so both cases take the same time. */
    private final String dummyHash;

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuthSessionService sessions;
    private final RateLimiter rateLimiter;
    private final AuthRateLimitProperties limits;
    private final AuditLogService auditLog;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, JwtService jwtService,
            AuthSessionService sessions, RateLimiter rateLimiter, AuthRateLimitProperties limits,
            AuditLogService auditLog) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.sessions = sessions;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.auditLog = auditLog;
        this.dummyHash = passwordEncoder.encode("timing-equalizer-not-a-real-password-1");
    }

    @Transactional
    public AuthResult register(RegisterRequest request, ClientInfo client) {
        rateLimiter.consume(REGISTER_IP_BUCKET, client.ipAddress(), limits.registerPerIp(),
                limits.registerPerIpWindow(), "TOO_MANY_REQUESTS",
                "Too many registrations from this network. Please try again later.");
        String email = ContactNormalizer.email(request.email());
        String phone = ContactNormalizer.phone(request.phone());
        if (phone == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PHONE",
                    "Enter a valid Sri Lankan phone number.");
        }
        if (users.existsByEmail(email)) {
            throw emailTaken();
        }
        if (users.existsByPhone(phone)) {
            throw phoneTaken();
        }
        User user = new User(request.fullName().trim(), email, phone,
                passwordEncoder.encode(request.password()), UserRole.CUSTOMER);
        try {
            user = users.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) { // concurrent registration with the same values
            String detail = String.valueOf(ex.getMostSpecificCause().getMessage());
            if (detail.contains("uq_users_phone")) {
                throw phoneTaken();
            }
            if (detail.contains("uq_users_email")) {
                throw emailTaken();
            }
            throw ex;
        }
        auditLog.record(new AuditEntry("ACCOUNT_REGISTERED", user.getId(), user.getRole().name(), "user",
                user.getId(), client.ipAddress(), null));
        return signIn(user, client);
    }

    /**
     * Email or mobile number plus password. Limits: attempts per IP address, and failed
     * attempts per account (temporary lock-out after repeated failures).
     */
    @Transactional
    public AuthResult login(LoginRequest request, ClientInfo client) {
        rateLimiter.consume(LOGIN_IP_BUCKET, client.ipAddress(), limits.loginPerIp(), limits.loginPerIpWindow(),
                "TOO_MANY_LOGIN_ATTEMPTS", "Too many sign-in attempts. Please wait and try again.");
        String loginId = request.loginId();
        Optional<User> found = findByLoginId(loginId);
        String accountKey = found.map(u -> "user:" + u.getId()).orElse("id:" + loginId.toLowerCase());
        rateLimiter.check(LOGIN_FAILURE_BUCKET, accountKey, limits.loginFailuresPerAccount(), limits.loginLockout(),
                "TOO_MANY_LOGIN_ATTEMPTS",
                "Too many failed sign-in attempts. Please wait a few minutes or reset your password.");

        String hash = found.map(User::getPasswordHash).orElse(dummyHash);
        boolean passwordMatches = passwordEncoder.matches(request.password(), hash);
        if (found.isEmpty() || !passwordMatches) {
            rateLimiter.record(LOGIN_FAILURE_BUCKET, accountKey);
            auditLog.recordIndependently(new AuditEntry("LOGIN_FAILED", found.map(User::getId).orElse(null), null,
                    "user", found.map(User::getId).orElse(null), client.ipAddress(), null));
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS",
                    "Email, mobile number or password is incorrect.");
        }
        User user = found.get();
        if (!user.isActive()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "This account is disabled.");
        }
        rateLimiter.reset(LOGIN_FAILURE_BUCKET, accountKey);
        auditLog.record(new AuditEntry("LOGIN_SUCCEEDED", user.getId(), user.getRole().name(), "user", user.getId(),
                client.ipAddress(), null));
        return signIn(user, client);
    }

    /** Rotates the refresh token from the cookie and issues a new access token. */
    @Transactional(noRollbackFor = ApiException.class)
    public AuthResult refresh(String refreshToken, ClientInfo client) {
        rateLimiter.consume(REFRESH_IP_BUCKET, client.ipAddress(), limits.refreshPerIp(), limits.refreshPerIpWindow(),
                "TOO_MANY_REQUESTS", "Too many requests. Please wait and try again.");
        StartedSession rotated = sessions.rotate(refreshToken, client);
        User user = users.findById(rotated.session().getUserId())
                .filter(User::isActive)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "SESSION_EXPIRED",
                        "Your session has ended. Please sign in again."));
        IssuedToken token = jwtService.issue(user, rotated.session().getPublicId());
        return new AuthResult(toResponse(token, user), rotated.refreshToken());
    }

    /** Ends the session of the refresh cookie. Always succeeds, even without a cookie. */
    @Transactional
    public void logout(String refreshToken, ClientInfo client) {
        sessions.revokeByToken(refreshToken, AuthSessionService.REASON_LOGOUT)
                .ifPresent(s -> auditLog.record(new AuditEntry("LOGOUT", s.getUserId(), null, "auth_session",
                        s.getPublicId(), client.ipAddress(), null)));
    }

    @Transactional(readOnly = true)
    public UserResponse currentUser(long userId) {
        return users.findById(userId)
                .filter(User::isActive)
                .map(UserResponse::from)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                        "Authentication is required."));
    }

    Optional<User> findByLoginId(String loginId) {
        if (loginId == null) {
            return Optional.empty();
        }
        if (loginId.contains("@")) {
            return users.findByEmail(ContactNormalizer.email(loginId));
        }
        String phone = ContactNormalizer.phone(loginId);
        return phone == null ? Optional.empty() : users.findByPhone(phone);
    }

    private AuthResult signIn(User user, ClientInfo client) {
        StartedSession started = sessions.start(user.getId(), client);
        IssuedToken token = jwtService.issue(user, started.session().getPublicId());
        return new AuthResult(toResponse(token, user), started.refreshToken());
    }

    private static AuthResponse toResponse(IssuedToken token, User user) {
        return new AuthResponse(token.value(), "Bearer", token.expiresAt(), token.expiresInSeconds(),
                UserResponse.from(user));
    }

    private static ConflictException emailTaken() {
        return new ConflictException("EMAIL_ALREADY_REGISTERED", "An account with this email already exists.");
    }

    private static ConflictException phoneTaken() {
        return new ConflictException("PHONE_ALREADY_REGISTERED",
                "An account with this phone number already exists.");
    }

    /** Response body plus the refresh token for the HttpOnly cookie (never in the body). */
    public record AuthResult(AuthResponse body, String refreshToken) {
    }

}
