package com.apgift.accounts.security;

import java.nio.charset.StandardCharsets;

/** Shared password rule: 8 to 72 bytes (BCrypt limit), at least one letter and one digit. */
public final class PasswordPolicy {

    public static final String MESSAGE =
            "must be 8 to 72 characters and contain at least one letter and one digit";

    private PasswordPolicy() {
    }

    /** Returns null when the password is acceptable, otherwise a reason. */
    public static String check(String password) {
        if (password == null || password.length() < 8
                || password.getBytes(StandardCharsets.UTF_8).length > 72
                || password.chars().noneMatch(Character::isLetter)
                || password.chars().noneMatch(Character::isDigit)) {
            return "password " + MESSAGE;
        }
        return null;
    }
}
