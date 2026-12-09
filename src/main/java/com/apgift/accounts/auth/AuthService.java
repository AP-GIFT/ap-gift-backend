package com.apgift.accounts.auth;

import com.apgift.accounts.auth.dto.AuthResponse;
import com.apgift.accounts.auth.dto.LoginRequest;
import com.apgift.accounts.auth.dto.RegisterRequest;
import com.apgift.accounts.auth.dto.UserResponse;
import com.apgift.accounts.security.JwtService;
import com.apgift.accounts.security.JwtService.IssuedToken;
import com.apgift.accounts.user.ContactNormalizer;
import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRepository;
import com.apgift.accounts.user.UserRole;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.ConflictException;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** One authentication service for customers and the owner. */
@Service
public class AuthService {

    /** Compared against when the email is unknown, so both cases take the same time. */
    private final String dummyHash;

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.dummyHash = passwordEncoder.encode("timing-equalizer-not-a-real-password-1");
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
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
        return toAuthResponse(user);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        Optional<User> found = users.findByEmail(ContactNormalizer.email(request.email()));
        String hash = found.map(User::getPasswordHash).orElse(dummyHash);
        boolean passwordMatches = passwordEncoder.matches(request.password(), hash);
        if (found.isEmpty() || !passwordMatches) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS",
                    "Email or password is incorrect.");
        }
        User user = found.get();
        if (!user.isActive()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "This account is disabled.");
        }
        return toAuthResponse(user);
    }

    @Transactional(readOnly = true)
    public UserResponse currentUser(long userId) {
        return users.findById(userId)
                .filter(User::isActive)
                .map(UserResponse::from)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                        "Authentication is required."));
    }

    private AuthResponse toAuthResponse(User user) {
        IssuedToken token = jwtService.issue(user);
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
}
