package com.apgift.accounts.auth.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Same login for customers and the owner. {@code identifier} is an email address or the
 * registered Sri Lankan mobile number. The older {@code email} field is still accepted.
 */
public record LoginRequest(
        @Size(max = 254) String identifier,
        @Size(max = 254) String email,
        @NotBlank @Size(max = 200) String password) {

    /** The identifier to look up: {@code identifier} when given, otherwise {@code email}. */
    @JsonIgnore
    public String loginId() {
        String value = identifier != null && !identifier.isBlank() ? identifier : email;
        return value == null ? null : value.trim();
    }

    @JsonIgnore
    @AssertTrue(message = "enter your email address or mobile number")
    public boolean isIdentifierPresent() {
        String id = loginId();
        return id != null && !id.isEmpty();
    }

    @Override
    public String toString() {
        return "LoginRequest[identifier=" + loginId() + "]";
    }
}
