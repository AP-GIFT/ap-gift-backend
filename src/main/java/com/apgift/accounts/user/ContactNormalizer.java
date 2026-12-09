package com.apgift.accounts.user;

import java.util.Locale;
import java.util.regex.Pattern;

/** Normalizes email addresses and Sri Lankan phone numbers before they are compared or stored. */
public final class ContactNormalizer {

    private static final Pattern NORMALIZED_PHONE = Pattern.compile("^\\+94[1-9]\\d{8}$");
    private static final Pattern SEPARATORS = Pattern.compile("[\\s\\-().]");

    private ContactNormalizer() {
    }

    public static String email(String raw) {
        return raw == null ? null : raw.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Accepts 0771234567, 771234567, 94771234567, +94 77 123 4567 or 0094771234567 and
     * returns +94771234567, or null when the value is not a valid Sri Lankan number.
     */
    public static String phone(String raw) {
        if (raw == null) {
            return null;
        }
        String digits = SEPARATORS.matcher(raw.trim()).replaceAll("");
        if (digits.startsWith("+94")) {
            digits = digits.substring(3);
        } else if (digits.startsWith("0094")) {
            digits = digits.substring(4);
        } else if (digits.startsWith("94") && digits.length() == 11) {
            digits = digits.substring(2);
        } else if (digits.startsWith("0") && digits.length() == 10) {
            digits = digits.substring(1);
        }
        String normalized = "+94" + digits;
        return NORMALIZED_PHONE.matcher(normalized).matches() ? normalized : null;
    }
}
