package com.apgift.accounts.profile;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Partial update: omitted (null) fields stay unchanged. */
public record UpdateProfileRequest(
        @Size(min = 2, max = 100) @Pattern(regexp = ".*\\S.*", message = "must not be blank") String fullName,
        @Email @Size(max = 254) String email,
        @Pattern(regexp = "^\\s*(\\+94|0094|94|0)?[\\s\\-]?[1-9]\\d(?:[\\s\\-]?\\d){7}\\s*$",
                message = "must be a valid Sri Lankan phone number, for example 0771234567")
        String phone,
        @Size(max = 200) String currentPassword) {

    @Override
    public String toString() {
        return "UpdateProfileRequest[fullName=" + fullName + ", email=" + email + ", phone=" + phone + "]";
    }
}
