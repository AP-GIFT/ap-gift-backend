package com.apgift.accounts.auth.dto;

import com.apgift.accounts.user.AccountStatus;
import com.apgift.accounts.user.User;
import com.apgift.accounts.user.UserRole;
import java.time.Instant;

/** Public view of an account. Never contains the password hash. */
public record UserResponse(
        Long id,
        String fullName,
        String email,
        String phone,
        UserRole role,
        AccountStatus status,
        boolean phoneVerified,
        Instant createdAt) {

    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(),
                user.getRole(), user.getStatus(), user.isPhoneVerified(), user.getCreatedAt());
    }
}
