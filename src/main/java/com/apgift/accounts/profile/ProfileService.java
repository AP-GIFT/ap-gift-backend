package com.apgift.accounts.profile;

import com.apgift.accounts.address.CustomerAddressService;
import com.apgift.accounts.auth.dto.UserResponse;
import com.apgift.accounts.session.AuthSessionService;
import com.apgift.accounts.user.ContactNormalizer;
import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The signed-in user's own profile (customers and the owner). Changing the email address or
 * phone number needs the current password; a new phone number must be verified again.
 */
@Service
public class ProfileService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogService auditLog;
    private final CustomerAddressService addresses;
    private final AuthSessionService sessions;

    public ProfileService(UserRepository users, PasswordEncoder passwordEncoder, AuditLogService auditLog,
            CustomerAddressService addresses, AuthSessionService sessions) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.auditLog = auditLog;
        this.addresses = addresses;
        this.sessions = sessions;
    }

    @Transactional(readOnly = true)
    public UserResponse get(long userId) {
        return UserResponse.from(activeUser(userId));
    }

    @Transactional(readOnly = true)
    public AccountSummaryResponse summary(long userId) {
        User user = activeUser(userId);
        long addressCount = addresses.countForUser(userId);
        int activeSessions = sessions.activeSessions(userId).size();
        return new AccountSummaryResponse(user.getCreatedAt(), user.isPhoneVerified(), addressCount,
                addresses.maxAddresses(), activeSessions);
    }

    @Transactional
    public UserResponse update(long userId, UpdateProfileRequest request) {
        User user = activeUser(userId);
        List<String> changed = new ArrayList<>();

        String email = request.email() == null ? null : ContactNormalizer.email(request.email());
        String phone = null;
        if (request.phone() != null) {
            phone = ContactNormalizer.phone(request.phone());
            if (phone == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PHONE",
                        "Enter a valid Sri Lankan phone number.");
            }
        }
        boolean emailChanges = email != null && !email.equals(user.getEmail());
        boolean phoneChanges = phone != null && !phone.equals(user.getPhone());
        if (emailChanges || phoneChanges) {
            if (request.currentPassword() == null || request.currentPassword().isBlank()) {
                throw new BusinessRuleException("CURRENT_PASSWORD_REQUIRED",
                        "Enter your current password to change your email address or phone number.");
            }
            if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
                throw new BusinessRuleException("CURRENT_PASSWORD_INCORRECT", "Your current password is incorrect.");
            }
        }
        if (request.fullName() != null) {
            String normalizedName = request.fullName().trim().replaceAll("\\s+", " ");
            if (!normalizedName.equals(user.getFullName())) {
                user.changeFullName(normalizedName);
                changed.add("fullName");
            }
        }
        if (emailChanges) {
            if (users.existsByEmailAndIdNot(email, userId)) {
                throw new ConflictException("EMAIL_ALREADY_REGISTERED", "An account with this email already exists.");
            }
            user.changeEmail(email);
            changed.add("email");
        }
        if (phoneChanges) {
            if (users.existsByPhoneAndIdNot(phone, userId)) {
                throw new ConflictException("PHONE_ALREADY_REGISTERED",
                        "An account with this phone number already exists.");
            }
            user.changePhone(phone);
            changed.add("phone");
        }
        if (!changed.isEmpty()) {
            users.saveAndFlush(user);
            auditLog.record("PROFILE_UPDATED", "user", userId, Map.of("fields", changed));
        }
        return UserResponse.from(user);
    }

    private User activeUser(long userId) {
        return users.findById(userId).filter(User::isActive)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                        "Authentication is required."));
    }
}
