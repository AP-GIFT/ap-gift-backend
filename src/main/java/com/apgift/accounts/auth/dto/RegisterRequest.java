package com.apgift.accounts.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Public customer registration. There is deliberately no role field: the role is always CUSTOMER. */
public record RegisterRequest(
        @NotBlank @Size(min = 2, max = 100) String fullName,
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank
        @Pattern(regexp = "^\\s*(\\+94|0094|94|0)?[\\s\\-]?[1-9]\\d(?:[\\s\\-]?\\d){7}\\s*$",
                message = "must be a valid Sri Lankan phone number, for example 0771234567")
        String phone,
        @NotBlank
        @Pattern(regexp = "^(?=.*\\p{L})(?=.*\\d).{8,72}$",
                message = "must be 8 to 72 characters and contain at least one letter and one digit")
        String password) {

    /** Surrounding spaces are not an error; trim before validation. */
    public RegisterRequest {
        fullName = fullName == null ? null : fullName.trim();
        email = email == null ? null : email.trim();
    }

    @Override
    public String toString() {
        return "RegisterRequest[fullName=" + fullName + ", email=" + email + ", phone=" + phone + "]";
    }
}
